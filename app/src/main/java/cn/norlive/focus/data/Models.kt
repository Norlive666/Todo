package cn.norlive.focus.data

enum class TimerMode(val id: String, val label: String) {
    FOCUS("focus", "专注"),
    SHORT_BREAK("short", "短休息"),
    LONG_BREAK("long", "长休息");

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
    val countdownNotification: Boolean = true,
    val finishedNotification: Boolean = true,
    val finishedVibration: Boolean = true,
    val finishedSound: Boolean = false,
    val breakFinishedVibration: Boolean = true,
    val breakFinishedSound: Boolean = false,
    val headphonesOnly: Boolean = false
) {
    fun durationSeconds(mode: TimerMode): Int = when (mode) {
        TimerMode.FOCUS -> focusMinutes.coerceIn(1, 180) * 60
        TimerMode.SHORT_BREAK -> shortBreakMinutes.coerceIn(1, 60) * 60
        TimerMode.LONG_BREAK -> longBreakMinutes.coerceIn(1, 120) * 60
    }
}

data class FocusTask(
    val id: String,
    val name: String,
    val estimatedPomodoros: Int = 1,
    val done: Boolean = false
)

data class FocusRecord(
    val taskId: String?,
    val taskName: String,
    val startMillis: Long,
    val endMillis: Long,
    val durationSeconds: Int,
    val spans: List<FocusSpan> = emptyList()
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
    val spans: List<FocusSpan> = emptyList()
) {
    val isRunning: Boolean get() = endTimeMillis > 0L
    val isStarted: Boolean get() = startedAtMillis > 0L

    fun liveRemainingSeconds(nowMillis: Long = System.currentTimeMillis()): Int {
        if (!isRunning) return remainingSeconds.coerceAtLeast(0)
        return ((endTimeMillis - nowMillis + 999L) / 1000L).toInt().coerceAtLeast(0)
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
