package cn.norlive.focus.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import cn.norlive.focus.MainActivity
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.TimerMode
import cn.norlive.focus.data.notificationKey
import cn.norlive.focus.data.due
import cn.norlive.focus.widget.FocusWidget

class TimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        val expected = intent.getLongExtra(EXTRA_END_MILLIS, -1L)
        if (action == ACTION_TIMER_EXPIRED && expected <= 0L) return
        val pending = goAsync()
        // The system's broadcast wake lock does not cover the Room write on our worker.
        val wake = runCatching {
            context.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Focus:Expiry")
                ?.apply { setReferenceCounted(false); acquire(10_000L) }
        }.getOrNull()
        val main = Handler(Looper.getMainLooper())
        FocusStore.execute(context, finished = {
            // Queue behind the completion alert posted by FocusStore.
            main.post {
                try { pending.finish() } finally {
                    runCatching { if (wake?.isHeld == true) wake.release() }
                }
            }
        }) { app ->
            // Widget pause/resume uses its own unscoped actions. Only accept
            // notification commands from the still-current running segment.
            if (action == ACTION_NOTE_PAUSE || action == ACTION_EXTEND || action == ACTION_SKIP) {
                val timer = FocusStore.state.value.timer
                if (!timer.isRunning || intent.dataString != "focus://timer/${timer.notificationKey}") return@execute
                if (timer.due(System.currentTimeMillis())) {
                    reconcile(app, timer.endTimeMillis)
                    return@execute
                }
            }
            when (action) {
                ACTION_PAUSE, ACTION_NOTE_PAUSE -> FocusStore.pauseTimer(app)
                ACTION_EXTEND -> FocusStore.extendTimer(app)
                ACTION_SKIP -> FocusStore.skipBreak(app)
                ACTION_RESUME -> FocusStore.startTimer(app)
                ACTION_TIMER_EXPIRED -> reconcile(app, expected)
                else -> Unit
            }
        }
    }

    companion object {
        internal const val ACTION_NOTE_PAUSE = "cn.norlive.focus.action.NOTE_PAUSE"
        internal const val ACTION_SKIP = "cn.norlive.focus.action.SKIP_BREAK"
        internal const val ACTION_EXTEND = "cn.norlive.focus.action.EXTEND"
        const val ACTION_TIMER_EXPIRED = "cn.norlive.focus.action.TIMER_EXPIRED"
        const val ACTION_PAUSE = "cn.norlive.focus.action.PAUSE"
        const val ACTION_RESUME = "cn.norlive.focus.action.RESUME"
        private const val EXTRA_END_MILLIS = "end_millis"
        private const val ALARM_REQUEST_CODE = 4201
        private const val TAG = "FocusAlarm"

        fun canScheduleExact(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            return context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
        }

        /** Run only through FocusStore's serial command queue. Never let a late alarm clear a new one. */
        fun reconcile(context: Context, expected: Long = -1L) {
            val t = FocusStore.state.value.timer
            when (Deadline.action(t.isRunning, t.isStopwatch, t.endTimeMillis, expected, System.currentTimeMillis())) {
                Deadline.Action.COMPLETE -> {
                    if (!FocusStore.completeTimerIfDue(context, t.endTimeMillis)) {
                        // A clock adjustment may have moved the deadline back into the future.
                        if (FocusStore.state.value.timer == t) scheduleAlarm(context, t.endTimeMillis)
                    }
                    return
                }
                Deadline.Action.REARM -> scheduleAlarm(context, t.endTimeMillis)
                Deadline.Action.IGNORE -> if (expected > 0L) return
            }
            FocusSessionService.sync(context)
            FocusWidget.refresh(context, FocusStore.state.value)
        }

        fun scheduleAlarm(context: Context, endMillis: Long) {
            if (endMillis <= 0L) return
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val pending = alarmPendingIntent(context, endMillis, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
            // A very short resumed timer may already have expired during the DB commit.
            // Scheduling a past trigger delivers it immediately instead of losing the event.
            val state = FocusStore.state.value
            val settings = state.settings
            val audibleOrVibrating = if (state.timer.mode == TimerMode.FOCUS)
                settings.finishedSound || settings.finishedVibration
            else settings.breakFinishedSound || settings.breakFinishedVibration
            if (canScheduleExact(context)) {
                if (audibleOrVibrating) {
                    try {
                        val open = PendingIntent.getActivity(context, 4202,
                            Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_TIMER),
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                        am.setAlarmClock(AlarmManager.AlarmClockInfo(endMillis, open), pending)
                        return
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "Alarm clock unavailable, trying exact idle alarm", e)
                    }
                }
                try {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endMillis, pending)
                    return
                } catch (e: RuntimeException) {
                    Log.w(TAG, "Exact alarm unavailable, using inexact backup", e)
                }
            }
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endMillis, pending)
            } catch (e: RuntimeException) {
                Log.e(TAG, "Cannot schedule backup alarm", e)
            }
        }

        fun cancelAlarm(context: Context) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val existing = alarmPendingIntent(context, 0L, PendingIntent.FLAG_NO_CREATE) ?: return
            // Do not invalidate the PendingIntent token. A stale broadcast is checked against Room.
            runCatching { am.cancel(existing) }.onFailure { Log.w(TAG, "Alarm already gone", it) }
        }

        private fun alarmPendingIntent(context: Context, endMillis: Long, flags: Int): PendingIntent? {
            val intent = Intent(context, TimerAlarmReceiver::class.java).apply {
                action = ACTION_TIMER_EXPIRED
                putExtra(EXTRA_END_MILLIS, endMillis)
            }
            return PendingIntent.getBroadcast(context, ALARM_REQUEST_CODE, intent,
                flags or PendingIntent.FLAG_IMMUTABLE)
        }
    }
}
