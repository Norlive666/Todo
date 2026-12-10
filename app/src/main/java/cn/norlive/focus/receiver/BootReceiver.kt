package cn.norlive.focus.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.timer.FocusSessionService
import cn.norlive.focus.timer.TimerAlarmReceiver
import cn.norlive.focus.timer.TimerAlertHelper

/**
 * Restores active Pomodoro alarms and ForegroundService after device reboot or app update.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        FocusStore.init(context)
        TimerAlertHelper.createChannels(context)

        val timer = FocusStore.state.value.timer
        if (timer.isRunning) {
            if (timer.endTimeMillis <= System.currentTimeMillis()) {
                FocusStore.completeTimerIfDue(context, timer.endTimeMillis)
            } else {
                TimerAlarmReceiver.scheduleAlarm(context, timer.endTimeMillis)
                FocusSessionService.startOrUpdate(context)
            }
        }
    }
}
