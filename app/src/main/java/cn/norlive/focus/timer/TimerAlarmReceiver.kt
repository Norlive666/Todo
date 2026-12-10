package cn.norlive.focus.timer

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import cn.norlive.focus.data.FocusStore

class TimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        FocusStore.init(context)
        when (intent.action) {
            ACTION_PAUSE -> FocusStore.pauseTimer(context)
            ACTION_RESUME -> FocusStore.startTimer(context)
            ACTION_STOP_SUPERVISION -> FocusStore.stopSupervisionForCurrentRound(context)
            ACTION_RESUME_SUPERVISION -> FocusStore.resumeSupervisionForCurrentRound(context)
            ACTION_TIMER_EXPIRED -> {
                val endMillis = intent.getLongExtra(EXTRA_END_MILLIS, -1L)
                FocusStore.completeTimerIfDue(context, endMillis)
            }
        }
    }

    companion object {
        const val ACTION_TIMER_EXPIRED = "cn.norlive.focus.action.TIMER_EXPIRED"
        const val ACTION_PAUSE = "cn.norlive.focus.action.PAUSE"
        const val ACTION_RESUME = "cn.norlive.focus.action.RESUME"
        const val ACTION_STOP_SUPERVISION = "cn.norlive.focus.action.STOP_SUPERVISION"
        const val ACTION_RESUME_SUPERVISION = "cn.norlive.focus.action.RESUME_SUPERVISION"
        private const val EXTRA_END_MILLIS = "end_millis"
        private const val ALARM_REQUEST_CODE = 4201

        fun canScheduleExact(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
            val am = context.getSystemService(AlarmManager::class.java) ?: return false
            return am.canScheduleExactAlarms()
        }

        fun scheduleAlarm(context: Context, endMillis: Long) {
            if (endMillis <= System.currentTimeMillis()) return
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val pending = alarmPendingIntent(context, endMillis, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
            try {
                if (canScheduleExact(context)) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endMillis, pending)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endMillis, pending)
                }
            } catch (_: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endMillis, pending)
            }
        }

        fun cancelAlarm(context: Context) {
            val am = context.getSystemService(AlarmManager::class.java) ?: return
            val existing = alarmPendingIntent(context, 0L, PendingIntent.FLAG_NO_CREATE)
            if (existing != null) {
                am.cancel(existing)
                existing.cancel()
            }
        }

        private fun alarmPendingIntent(context: Context, endMillis: Long, flags: Int): PendingIntent? {
            val intent = Intent(context, TimerAlarmReceiver::class.java).apply {
                action = ACTION_TIMER_EXPIRED
                putExtra(EXTRA_END_MILLIS, endMillis)
            }
            return PendingIntent.getBroadcast(
                context,
                ALARM_REQUEST_CODE,
                intent,
                flags or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
