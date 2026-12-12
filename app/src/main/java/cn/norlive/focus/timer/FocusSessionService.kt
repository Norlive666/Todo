package cn.norlive.focus.timer

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.IntentFilter
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.text.format.DateFormat
import android.util.Log
import android.graphics.Color
import android.graphics.drawable.Icon
import android.net.Uri
import cn.norlive.focus.data.notificationKey
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import cn.norlive.focus.MainActivity
import cn.norlive.focus.R
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.TimerMode
import cn.norlive.focus.data.useForegroundTimer
import cn.norlive.focus.data.needsAmbient
import cn.norlive.focus.data.AppState
import cn.norlive.focus.data.elapsedMillis
import cn.norlive.focus.data.TimerSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import cn.norlive.focus.audio.Ambience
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
    private var observer: Job? = null
    private var latestStart = 0
    private val power by lazy { getSystemService(POWER_SERVICE) as PowerManager }
    private val icons by lazy { TimerIcon(this) }
    private val island by lazy { LiveTimer.tryIsland(this) }
    private var standardOnly = false
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val current = FocusStore.state.value
            if (inForeground && current.useForegroundTimer()) {
                runClock(current.timer)
            }
        }
    }
    private var inForeground = false
    private val ambience by lazy { Ambience(this) }

    override fun onCreate() {
        super.onCreate()
        TimerAlertHelper.createChannels(this)
        ContextCompat.registerReceiver(this, screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_TIME_CHANGED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStart = startId
        if (FocusStore.ready.value) observeSession()
        else FocusStore.execute(this, {
            serviceScope.launch {
                if (FocusStore.ready.value) observeSession() else stopSelfResult(startId)
            }
        }) { }
        return START_STICKY
    }

    // Continue observing the durable state even if a second service launch is
    // refused by the OS when the next phase starts in the background.
    private fun observeSession() {
        if (observer?.isActive == true) {
            val current = FocusStore.state.value
            if (current.useForegroundTimer()) promote(current) else stopSelfCleanly()
            return
        }
        observer = serviceScope.launch {
            FocusStore.state
                .distinctUntilChanged { a, b -> a.timer == b.timer && a.settings == b.settings }
                .collectLatest { state ->
                    tickJob?.cancel()
                    if (!state.useForegroundTimer()) {
                        stopSelfCleanly()
                        return@collectLatest
                    }
                    promote(state)
                    runClock(state.timer, alreadyPosted=true)
                    ambience.sync(state)
                }
        }
    }

    private fun promote(state: AppState) {
        val type = if (Build.VERSION.SDK_INT >= 34) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                (if (state.needsAmbient()) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0)
        } else 0
        post(state,System.currentTimeMillis(),power.isInteractive) { notification ->
            ServiceCompat.startForeground(this,TimerAlertHelper.NOTIF_ID_SESSION,notification,type)
        }
        inForeground = true
    }

    private fun post(state: AppState, now: Long, interactive: Boolean, send: (Notification)->Unit) {
        val enhanced = !standardOnly && (island || LiveTimer.androidLive) && IslandContent.enabled(state,now)
        try {
            send(buildOngoingNotification(state,now,interactive,enhanced))
        } catch(e: RuntimeException) {
            if(!enhanced) throw e
            // A ROM may reject an extension. Retry once with the original notification.
            standardOnly=true
            Log.w("FocusClock","Using standard timer notification",e)
            send(buildOngoingNotification(state,now,interactive,false))
        }
    }

    // An independent, bounded check while the CPU is available. AlarmManager
    // handles deep sleep. Never declare success merely because a command was queued.
    private fun runClock(snapshot: TimerSnapshot, alreadyPosted: Boolean = false) {
        tickJob?.cancel()
        tickJob = serviceScope.launch {
            val end = snapshot.endTimeMillis
            var lastText = if(alreadyPosted && !snapshot.isStopwatch)
                countdownText(end,System.currentTimeMillis(),power.isInteractive) else ""
            var posted = alreadyPosted
            var retry = 1000L
            while (isActive) {
                val state = FocusStore.state.value
                if (!state.useForegroundTimer() || state.timer != snapshot) break
                val now = System.currentTimeMillis()
                val interactive = power.isInteractive
                // Only the Xiaomi text template needs ticks for a stopwatch. The ordinary
                // notification (and Android Live Update) already has a native chronometer.
                if (snapshot.isStopwatch && (standardOnly || !island || !IslandContent.enabled(state,now))) break
                val text = if (!snapshot.isStopwatch) countdownText(end,now,interactive)
                    else if (interactive) IslandContent.clock(snapshot,now) else "计时中"
                if (snapshot.isStopwatch && posted) {
                    lastText=text
                    posted=false
                }
                if (text != lastText) {
                    try {
                        post(state,now,interactive) { note ->
                            getSystemService(NotificationManager::class.java)?.notify(TimerAlertHelper.NOTIF_ID_SESSION,note)
                        }
                        lastText = text
                    } catch (e: RuntimeException) {
                        Log.w("FocusClock", "Notification update failed", e)
                    }
                }
                if (snapshot.isStopwatch) {
                    if (!interactive) break
                    delay(1000L - snapshot.elapsedMillis(now)%1000L)
                    continue
                }
                val wait = Deadline.waitMillis(end, now, interactive)
                if (wait > 0) {
                    delay(wait)
                    continue
                }
                val finished = CompletableDeferred<Unit>()
                FocusStore.execute(this@FocusSessionService, { finished.complete(Unit) }) {
                    FocusStore.completeTimerIfDue(it, end)
                }
                finished.await()
                if (FocusStore.state.value.timer != snapshot) break
                // For example, retry a transient DB failure without busy looping.
                delay(retry)
                retry = minOf(retry * 2, 30_000L)
            }
        }
    }

    private fun countdownText(end: Long, now: Long, interactive: Boolean): String = when {
        now >= end -> "00:00"
        interactive -> formatClock(Deadline.seconds(end, now))
        else -> DateFormat.getTimeFormat(this).format(java.util.Date(end)) + " 结束"
    }

    private fun buildOngoingNotification(state: AppState, now: Long, interactive: Boolean,
                                         enhanced: Boolean): Notification {
        val timer = state.timer
        val title = when (timer.mode) {
            TimerMode.STOPWATCH -> "正计时"
            TimerMode.FOCUS -> "专注中"
            else -> "休息中"
        }
        val subtitle = if (timer.mode.isWork)
            IslandContent.singleLine(timer.activeTaskName).ifBlank { "自由专注" }
        else timer.mode.label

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

        val time = if (timer.isStopwatch) "" else countdownText(timer.endTimeMillis, now, interactive)
        val glyph = if (timer.mode.isWork) R.drawable.ic_timer_focus else R.drawable.ic_timer_break
        val builder = Notification.Builder(this, TimerAlertHelper.CHANNEL_SESSION)
            .setSmallIcon(glyph)
            .setColor(if (timer.mode.isWork) Color.rgb(0, 133, 118) else Color.rgb(174, 100, 0))
            .setContentTitle(subtitle)
            .setContentText(if (timer.isStopwatch) title else "$title  ·  $time")
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setWhen(if (timer.isStopwatch) timer.runningSince - timer.spans.sumOf { it.end - it.start } else timer.endTimeMillis)
            .setShowWhen(timer.isStopwatch)
            .setUsesChronometer(timer.isStopwatch)
            .setCategory(Notification.CATEGORY_PROGRESS)
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        }
        if (enhanced && !timer.isStopwatch) {
            builder.setSmallIcon(icons.icon(timer, now, color = false))
        }
        val actions = IslandContent.controls(timer).associate { control ->
            val command = when (control.key) {
                IslandContent.EXTEND -> TimerAlarmReceiver.ACTION_EXTEND
                IslandContent.SKIP -> TimerAlarmReceiver.ACTION_SKIP
                else -> TimerAlarmReceiver.ACTION_NOTE_PAUSE
            }
            val intent = Intent(this, TimerAlarmReceiver::class.java)
                .setAction(command)
                .setData(Uri.parse("focus://timer/${timer.notificationKey}"))
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            val tap = PendingIntent.getBroadcast(this, 7501, intent, PendingIntent.FLAG_IMMUTABLE)
            val action = Notification.Action.Builder(null as Icon?, control.title, tap).build()
            builder.addAction(action)
            control.key to action
        }
        val note = builder.build()
        if (enhanced) LiveTimer.attach(note, state, now, interactive, island, title, subtitle, time, icons, actions)
        return note
    }

    private fun stopSelfCleanly() {
        tickJob?.cancel()
        tickJob = null
        if (inForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            inForeground = false
        }
        stopSelfResult(latestStart)
    }

    override fun onDestroy() {
        tickJob?.cancel()
        unregisterReceiver(screen)
        ambience.close()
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
            if (!FocusStore.state.value.useForegroundTimer()) {
                stopOngoing(appCtx)
                return
            }
            val intent = Intent(appCtx, FocusSessionService::class.java)
            try {
                ContextCompat.startForegroundService(appCtx, intent)
            } catch (e: RuntimeException) {
                Log.w("FocusClock", "Service unavailable, relying on scheduled alarm", e)
            }
        }

        private fun stopOngoing(context: Context) {
            context.stopService(Intent(context, FocusSessionService::class.java))
            // Remove a stale notification left after a process restart. An active
            // foreground notification is separately removed in onDestroy.
            runCatching {
                context.getSystemService(NotificationManager::class.java)
                    ?.cancel(TimerAlertHelper.NOTIF_ID_SESSION)
            }
        }

        fun sync(context: Context) = startOrUpdate(context)
    }
}
