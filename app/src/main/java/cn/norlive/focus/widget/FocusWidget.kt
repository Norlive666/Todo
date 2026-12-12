package cn.norlive.focus.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import cn.norlive.focus.MainActivity
import cn.norlive.focus.R
import cn.norlive.focus.data.*
import cn.norlive.focus.timer.FocusSessionService
import cn.norlive.focus.timer.TimerAlarmReceiver

class FocusWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        FocusStore.execute(context, { pending.finish() }) {
            FocusStore.completeTimerIfDue(it)
            refresh(it, FocusStore.state.value)
        }
    }

    companion object {
        fun refresh(context: Context, state: AppState) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, FocusWidget::class.java))
            if (ids.isEmpty()) return
            val timer = state.timer
            val now = System.currentTimeMillis()
            val running = timer.isRunning
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            val open = PendingIntent.getActivity(context, 15, Intent(context, MainActivity::class.java)
                .setAction(MainActivity.ACTION_OPEN_TIMER), flags)
            val action = if (running) TimerAlarmReceiver.ACTION_PAUSE else TimerAlarmReceiver.ACTION_RESUME
            val toggle = PendingIntent.getBroadcast(context, 16,
                Intent(context, TimerAlarmReceiver::class.java).setAction(action), flags)
            val views = RemoteViews(context.packageName, R.layout.focus_widget)
            val task = if (timer.isStarted) timer.activeTaskName else state.tasks.firstOrNull {
                it.id == state.selectedTaskId && !it.done
            }?.name.orEmpty()
            views.setTextViewText(R.id.caption, timer.mode.label +
                if (timer.mode.isWork && task.isNotBlank()) "  ·  $task" else "")
            views.setViewVisibility(R.id.running, if (running) View.VISIBLE else View.GONE)
            views.setViewVisibility(R.id.idle, if (running) View.GONE else View.VISIBLE)
            views.setTextViewText(R.id.idle, FocusSessionService.formatClock(timer.displaySeconds(now)))
            val offset = if (timer.isStopwatch) -timer.elapsedMillis(now) else timer.endTimeMillis - now
            views.setChronometerCountDown(R.id.running, !timer.isStopwatch)
            views.setChronometer(R.id.running, SystemClock.elapsedRealtime() + offset, null, running)
            views.setTextViewText(R.id.toggle, when {
                running -> "暂停"
                timer.isStarted -> "继续"
                else -> "开始"
            })
            views.setOnClickPendingIntent(R.id.widget_root, open)
            views.setOnClickPendingIntent(R.id.toggle, toggle)
            manager.updateAppWidget(ids, views)
        }
    }
}
