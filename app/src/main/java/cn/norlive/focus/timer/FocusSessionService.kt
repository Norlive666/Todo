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
import cn.norlive.focus.data.useForegroundTimer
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
 * Native Foreground Service that drives the Pomodoro countdown cleanly in the background.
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

        if (!state.useForegroundTimer()) {
            stopSelfCleanly()
            return START_NOT_STICKY
        }

        if (state.timer.endTimeMillis <= now) {
            FocusStore.completeTimerIfDue(this, state.timer.endTimeMillis)
            if (!FocusStore.state.value.useForegroundTimer()) {
                stopSelfCleanly()
                return START_NOT_STICKY
            }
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
        tickJob?.cancel()
        tickJob = serviceScope.launch {
            while (isActive) {
                val state = FocusStore.state.value
                val timer = state.timer
                if (!state.useForegroundTimer()) {
                    stopSelfCleanly()
                    break
                }
                val now = System.currentTimeMillis()
                if (now >= timer.endTimeMillis) {
                    FocusStore.completeTimerIfDue(this@FocusSessionService, timer.endTimeMillis)
                    if (!FocusStore.state.value.useForegroundTimer()) {
                        stopSelfCleanly()
                        break
                    }
                }
                // Android draws the countdown. Recheck wall time after clock changes.
                delay((timer.endTimeMillis - now).coerceIn(100L, 60_000L))
            }
        }
    }

    private fun buildOngoingNotification(): Notification {
        val timer = FocusStore.state.value.timer
        val title = when (timer.mode) {
            TimerMode.FOCUS -> "专注中"
            TimerMode.SHORT_BREAK -> "短休息中"
            TimerMode.LONG_BREAK -> "长休息中"
        }

        val subtitle = if (timer.activeTaskName.isNotBlank() && timer.mode == TimerMode.FOCUS) {
            timer.activeTaskName
        } else {
            if (timer.mode == TimerMode.FOCUS) "自由专注 · 点击返回番茄钟" else "放松片刻 · 点击返回番茄钟"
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

        return NotificationCompat.Builder(this, TimerAlertHelper.CHANNEL_SESSION)
            .setSmallIcon(R.drawable.ic_focus_notif)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setWhen(timer.endTimeMillis)
            .setShowWhen(true)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setSilent(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, "暂停计时", pauseIntent)
            .build()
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
            if (!FocusStore.state.value.useForegroundTimer()) {
                appCtx.stopService(Intent(appCtx, FocusSessionService::class.java))
                return
            }
            val intent = Intent(appCtx, FocusSessionService::class.java)
            try {
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (_: RuntimeException) {
                // AlarmManager remains scheduled, possibly inexactly
            }
        }

        fun sync(context: Context) {
            val appCtx = context.applicationContext
            FocusStore.init(appCtx)
            if (FocusStore.state.value.useForegroundTimer()) {
                startOrUpdate(appCtx)
            } else {
                appCtx.stopService(Intent(appCtx, FocusSessionService::class.java))
            }
        }
    }
}
