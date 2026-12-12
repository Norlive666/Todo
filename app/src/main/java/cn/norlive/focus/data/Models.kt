package cn.norlive.focus.data

enum class TimerMode(val id: String, val label: String) {
    FOCUS("focus", "专注"),
    SHORT_BREAK("short", "短休息"),
    LONG_BREAK("long", "长休息"),
    STOPWATCH("up", "正计时");

    val isWork get() = this == FOCUS || this == STOPWATCH

    companion object {
        fun fromId(id: String?): TimerMode = entries.firstOrNull { it.id == id } ?: FOCUS
    }
}

data class TimerSettings(
    val focusMinutes: Int = 25,
    val shortBreakMinutes: Int = 5,
    val longBreakMinutes: Int = 15,
    val roundsBeforeLongBreak: Int = 4,
    val autoAdvance: Boolean = false,
    val darkTheme: Boolean = false,
    val themeHex: String = DEFAULT_THEME,
    val chartPalette: Int = 0,
    val countdownNotification: Boolean = true,
    val liveTimer: Boolean = true,
    val finishedNotification: Boolean = true,
    val finishedVibration: Boolean = true,
    val finishedSound: Boolean = false,
    val breakFinishedVibration: Boolean = true,
    val breakFinishedSound: Boolean = false,
    val headphonesOnly: Boolean = false,
    val goalMinutes: Int = 120,
    val haptics: Boolean = true,
    val ambient: String = "off",
    val ambientVolume: Int = 25,
    val cueVolume: Int = 70,
    val focusTone: Int = 0,
    val breakTone: Int = 1,
    val autoImmersive: Boolean = false,
    val keepAwake: Boolean = true
) {
    fun durationSeconds(mode: TimerMode): Int = when (mode) {
        TimerMode.STOPWATCH -> 0
        TimerMode.FOCUS -> focusMinutes.coerceIn(1, 180) * 60
        TimerMode.SHORT_BREAK -> shortBreakMinutes.coerceIn(1, 60) * 60
        TimerMode.LONG_BREAK -> longBreakMinutes.coerceIn(1, 120) * 60
    }
}

data class FocusTask(
    val id: String,
    val name: String,
    val estimatedPomodoros: Int = 1,
    val done: Boolean = false,
    val category: String = "未分类"
)

data class FocusRecord(
    val taskId: String?,
    val taskName: String,
    val startMillis: Long,
    val endMillis: Long,
    val durationSeconds: Int,
    val spans: List<FocusSpan> = emptyList(),
    val category: String = "未分类",
    val stopwatch: Boolean = false
)

data class ImportResult(
    val importedRecords: Int,
    val skippedDuplicates: Int,
    val importedTasks: Int = 0
)

data class TimerSnapshot(
    val mode: TimerMode = TimerMode.FOCUS,
    val remainingSeconds: Int = 25 * 60,
    val totalSeconds: Int = 25 * 60,
    val endTimeMillis: Long = 0L,
    val startedAtMillis: Long = 0L,
    val activeTaskId: String? = null,
    val activeTaskName: String = "",
    val segmentMillis: Long = remainingSeconds * 1000L,
    val spans: List<FocusSpan> = emptyList(),
    val runningSince: Long = 0L,
    val activeCategory: String = "未分类"
) {
    val isStopwatch: Boolean get() = mode == TimerMode.STOPWATCH
    val isRunning: Boolean get() = if (isStopwatch) runningSince > 0L else endTimeMillis > 0L
    val isStarted: Boolean get() = startedAtMillis > 0L

    fun liveRemainingSeconds(nowMillis: Long = System.currentTimeMillis()): Int {
        if (!isRunning) return remainingSeconds.coerceAtLeast(0)
        return cn.norlive.focus.timer.Deadline.seconds(endTimeMillis, nowMillis)
    }
}

data class AppState(
    val settings: TimerSettings = TimerSettings(),
    val timer: TimerSnapshot = TimerSnapshot(),
    val cycleCount: Int = 0,
    val selectedTaskId: String? = null,
    val tasks: List<FocusTask> = emptyList(),
    val records: List<FocusRecord> = emptyList()
)
