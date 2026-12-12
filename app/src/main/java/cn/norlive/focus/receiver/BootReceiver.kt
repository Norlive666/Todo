package cn.norlive.focus.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.due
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

        val pending = goAsync()
        FocusStore.execute(context, { pending.finish() }) { app ->
            TimerAlertHelper.createChannels(app)

            val timer = FocusStore.state.value.timer
            if (timer.isRunning) {
                if (timer.due(System.currentTimeMillis())) {
                    FocusStore.completeTimerIfDue(app, timer.endTimeMillis)
                } else {
                    if (!timer.isStopwatch) TimerAlarmReceiver.scheduleAlarm(app, timer.endTimeMillis)
                    FocusSessionService.startOrUpdate(app)
                }
            }
            cn.norlive.focus.widget.FocusWidget.refresh(app, FocusStore.state.value)
        }
    }
}
