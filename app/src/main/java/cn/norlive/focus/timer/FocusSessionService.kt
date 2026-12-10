package cn.norlive.focus.timer

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import cn.norlive.focus.MainActivity
import cn.norlive.focus.R
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.TimerMode
import cn.norlive.focus.guard.AccessibilityHelper
import cn.norlive.focus.guard.FocusAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Native Foreground Service that drives the Pomodoro countdown and keeps the process
 * high-priority while a focus session is active (inspired by Reef's FocusModeService
 * and Mindful's FocusSessionService).
 *
 * Key improvements over Focus 1.x:
 * - Returns START_STICKY so Android automatically restarts the service if reclaimed.
 * - Never kills or stops supervision in onTaskRemoved() when Focus is swiped in Recents.
 * - Updates the live countdown every second natively and completes reliably even in background.
 */
class FocusSessionService : Service() {
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var tickJob: Job? = null
    private var inForeground = false

    override fun onCreate() {
        super.onCreate()
        FocusStore.init(this)
        TimerAlertHelper.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        FocusStore.init(this)
        val state = FocusStore.state.value
        val now = System.currentTimeMillis()

        if (!state.timer.isRunning) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        if (state.timer.endTimeMillis <= now) {
            FocusStore.completeTimerIfDue(this, state.timer.endTimeMillis)
            if (!FocusStore.state.value.timer.isRunning) {
                stopSelfCleanly()
                return START_NOT_STICKY
            }
        }

        // If user granted optional WRITE_SECURE_SETTINGS and supervision is enabled, ensure A11y is alive.
        if (FocusStore.isSupervisionActive(this) && !AccessibilityHelper.isServiceConnected()) {
            AccessibilityHelper.tryAutoRestoreAccessibility(this)
        }

        promoteOrUpdateForeground()
        ensureTickerRunning()
        return START_STICKY
    }

    private fun promoteOrUpdateForeground() {
        val notification = buildOngoingNotification()
        if (!inForeground) {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            }
            ServiceCompat.startForeground(this, TimerAlertHelper.NOTIF_ID_SESSION, notification, type)
            inForeground = true
            FocusStore.addDiagnostic(this, "番茄前台服务已启动")
        } else {
            val nm = getSystemService(NotificationManager::class.java)
            try {
                nm?.notify(TimerAlertHelper.NOTIF_ID_SESSION, notification)
            } catch (_: SecurityException) {
                // Ignore if notification permission revoked mid-session
            }
        }
    }

    private fun ensureTickerRunning() {
        if (tickJob?.isActive == true) return
        tickJob = serviceScope.launch {
            var tickCounter = 0
            while (isActive) {
                val state = FocusStore.state.value
                val timer = state.timer
                if (!timer.isRunning) {
                    stopSelfCleanly()
                    break
                }
                val now = System.currentTimeMillis()
                if (now >= timer.endTimeMillis) {
                    FocusStore.completeTimerIfDue(this@FocusSessionService, timer.endTimeMillis)
                    if (!FocusStore.state.value.timer.isRunning) {
                        stopSelfCleanly()
                        break
                    }
                }
                if (tickCounter % 2 == 0 &&
                    FocusStore.isSupervisionActive(this@FocusSessionService, now) &&
                    AccessibilityHelper.isScreenInteractiveAndUnlocked(this@FocusSessionService)
                ) {
                    FocusAccessibilityService.requestHeartbeatCheck()
                }
                tickCounter++
                promoteOrUpdateForeground()
                delay(1000L)
            }
        }
    }

    private fun buildOngoingNotification(): Notification {
        val state = FocusStore.state.value
        val timer = state.timer
        val remaining = timer.liveRemainingSeconds()
        val formatted = formatClock(remaining)
        val supervisionOn = FocusStore.isSupervisionActive(this) && AccessibilityHelper.isServiceConnected()

        val title = when (timer.mode) {
            TimerMode.FOCUS -> if (supervisionOn) "专注监督中 · $formatted" else "专注中 · $formatted"
            TimerMode.SHORT_BREAK -> "短休息中 · $formatted"
            TimerMode.LONG_BREAK -> "长休息中 · $formatted"
        }

        val subtitle = buildString {
            if (timer.activeTaskName.isNotBlank() && timer.mode == TimerMode.FOCUS) {
                append(timer.activeTaskName)
            } else {
                append(if (timer.mode == TimerMode.FOCUS) "自由专注" else "放松片刻")
            }
            if (timer.mode == TimerMode.FOCUS && state.guard.enabled && state.guard.hasEnabledRule()) {
                append(" · ")
                append(
                    when {
                        !AccessibilityHelper.isAuthorized(this@FocusSessionService) -> "无障碍未授权"
                        !AccessibilityHelper.isServiceConnected() -> "无障碍未连接"
                        timer.endTimeMillis == timer.supervisionStoppedForEnd -> "本轮监督已停"
                        else -> "页面监督已开启"
                    }
                )
            }
        }

        val openIntent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_OPEN_TIMER
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            TimerAlertHelper.NOTIF_ID_SESSION,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = PendingIntent.getBroadcast(
            this,
            7501,
            Intent(this, TimerAlarmReceiver::class.java).setAction(TimerAlarmReceiver.ACTION_PAUSE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, TimerAlertHelper.CHANNEL_SESSION)
            .setSmallIcon(R.drawable.ic_focus_notif)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "暂停计时", pauseIntent)

        if (timer.mode == TimerMode.FOCUS && state.guard.enabled && state.guard.hasEnabledRule()) {
            if (timer.isFocusSupervisionWindowActive()) {
                val stopGuardIntent = PendingIntent.getBroadcast(
                    this,
                    7502,
                    Intent(this, TimerAlarmReceiver::class.java).setAction(TimerAlarmReceiver.ACTION_STOP_SUPERVISION),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "停止监督", stopGuardIntent)
            } else {
                val resumeGuardIntent = PendingIntent.getBroadcast(
                    this,
                    7503,
                    Intent(this, TimerAlarmReceiver::class.java).setAction(TimerAlarmReceiver.ACTION_RESUME_SUPERVISION),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(0, "恢复监督", resumeGuardIntent)
            }
        }

        return builder.build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Like Reef, Mindful, and GKD: do NOT stop focus or supervision when swiped from Recents.
        FocusStore.addDiagnostic(this, "应用卡片已从最近任务移除，前台计时与监督保持运行")
        super.onTaskRemoved(rootIntent)
    }

    private fun stopSelfCleanly() {
        tickJob?.cancel()
        tickJob = null
        if (inForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            inForeground = false
        }
        stopSelf()
    }

    override fun onDestroy() {
        tickJob?.cancel()
        serviceScope.cancel()
        if (inForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            inForeground = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun formatClock(seconds: Int): String {
            val s = seconds.coerceAtLeast(0)
            val m = s / 60
            val r = s % 60
            return String.format(Locale.US, "%02d:%02d", m, r)
        }

        fun startOrUpdate(context: Context) {
            val appCtx = context.applicationContext
            FocusStore.init(appCtx)
            if (!FocusStore.state.value.timer.isRunning) {
                appCtx.stopService(Intent(appCtx, FocusSessionService::class.java))
                return
            }
            val intent = Intent(appCtx, FocusSessionService::class.java)
            try {
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (e: RuntimeException) {
                FocusStore.addDiagnostic(appCtx, "前台服务启动失败 · ${e.javaClass.simpleName}")
            }
        }

        fun sync(context: Context) {
            val appCtx = context.applicationContext
            FocusStore.init(appCtx)
            if (FocusStore.state.value.timer.isRunning) {
                startOrUpdate(appCtx)
            } else {
                appCtx.stopService(Intent(appCtx, FocusSessionService::class.java))
            }
        }
    }
}
