package cn.norlive.focus.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.guard.AccessibilityHelper
import cn.norlive.focus.timer.FocusSessionService
import cn.norlive.focus.timer.TimerAlarmReceiver
import cn.norlive.focus.timer.TimerAlertHelper

/**
 * Restores active Pomodoro alarms, ForegroundService, and optional WRITE_SECURE_SETTINGS
 * Accessibility binding after device reboot or app update (inspired by Reef, Mindful, and GKD).
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        FocusStore.init(context)
        TimerAlertHelper.createChannels(context)
        FocusStore.addDiagnostic(
            context,
            if (action == Intent.ACTION_BOOT_COMPLETED) "系统启动完成，正在恢复专注服务" else "应用更新完成，正在恢复专注服务"
        )

        val timer = FocusStore.state.value.timer
        if (timer.isRunning) {
            if (timer.endTimeMillis <= System.currentTimeMillis()) {
                FocusStore.completeTimerIfDue(context, timer.endTimeMillis)
            } else {
                TimerAlarmReceiver.scheduleAlarm(context, timer.endTimeMillis)
                FocusSessionService.startOrUpdate(context)
            }
        }

        AccessibilityHelper.tryAutoRestoreAccessibility(context)
    }
}
