package cn.norlive.focus.data

enum class TimerMode(val id: String, val label: String) {
    FOCUS("focus", "专注"),
    SHORT_BREAK("short", "短休息"),
    LONG_BREAK("long", "长休息");

    companion object {
        fun fromId(id: String?): TimerMode = entries.firstOrNull { it.id == id } ?: FOCUS
    }
}

enum class GuardScope(val id: String, val label: String) {
    APP("app", "整个应用"),
    KEYWORD("keyword", "指定页面关键词"),
    BILI("bili", "B 站学习模式");

    companion object {
        fun fromId(id: String?): GuardScope = entries.firstOrNull { it.id == id } ?: APP
    }
}

enum class GuardAction(val id: String, val label: String) {
    OPEN_FOCUS("open_focus", "直接跳回 Focus（推荐）"),
    EXIT_HOME("exit_home", "仅返回桌面"),
    BACK("back", "返回上一页"),
    NOTIFY("notify", "系统通知"),
    TOAST("toast", "轻度提醒"),
    RECORD("record", "仅记录");

    companion object {
        fun fromId(id: String?): GuardAction = when (id) {
            "home", "open_focus" -> OPEN_FOCUS
            "exit_home" -> EXIT_HOME
            else -> entries.firstOrNull { it.id == id } ?: OPEN_FOCUS
        }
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
    val finishedSound: Boolean = false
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
    val done: Boolean = false,
    val keywords: String = "",
    val courses: String = ""
)

data class FocusRecord(
    val taskId: String?,
    val taskName: String,
    val startMillis: Long,
    val endMillis: Long,
    val durationSeconds: Int
)

data class TimerSnapshot(
    val mode: TimerMode = TimerMode.FOCUS,
    val remainingSeconds: Int = 25 * 60,
    val totalSeconds: Int = 25 * 60,
    val endTimeMillis: Long = 0L,
    val startedAtMillis: Long = 0L,
    val activeTaskId: String? = null,
    val activeTaskName: String = "",
    val activeTaskKeywords: String = "",
    val activeTaskCourses: String = "",
    val supervisionStoppedForEnd: Long = 0L
) {
    val isRunning: Boolean get() = endTimeMillis > 0L
    val isStarted: Boolean get() = startedAtMillis > 0L

    fun liveRemainingSeconds(nowMillis: Long = System.currentTimeMillis()): Int {
        if (!isRunning) return remainingSeconds.coerceAtLeast(0)
        return ((endTimeMillis - nowMillis + 999L) / 1000L).toInt().coerceAtLeast(0)
    }

    fun isFocusSupervisionWindowActive(nowMillis: Long = System.currentTimeMillis()): Boolean {
        return mode == TimerMode.FOCUS &&
            endTimeMillis > nowMillis &&
            endTimeMillis != supervisionStoppedForEnd
    }
}

data class AppRule(
    val packageName: String,
    val scope: GuardScope = GuardScope.APP,
    val action: GuardAction = GuardAction.OPEN_FOCUS,
    val enabled: Boolean = true,
    val words: String = "",
    val biliShort: Boolean = true,
    val biliRecommend: Boolean = false,
    val biliComments: Boolean = false,
    val biliAllowSearch: Boolean = true,
    val biliRestrictVideo: Boolean = false,
    val biliKeywords: String = "STM32、Linux、数学、嵌入式、网课",
    val biliCourses: String = ""
)

data class GuardConfig(
    val enabled: Boolean = false,
    val rules: Map<String, AppRule> = emptyMap()
) {
    fun hasEnabledRule(): Boolean = rules.values.any { it.enabled }
}

data class DistractionLog(
    val startMillis: Long,
    val endMillis: Long,
    val seconds: Int,
    val packageName: String,
    val reason: String,
    val actionId: String
)

data class DiagnosticEntry(
    val timeMillis: Long,
    val message: String
)

data class InstalledApp(
    val packageName: String,
    val label: String
)

data class AppState(
    val settings: TimerSettings = TimerSettings(),
    val timer: TimerSnapshot = TimerSnapshot(),
    val cycleCount: Int = 0,
    val selectedTaskId: String? = null,
    val tasks: List<FocusTask> = emptyList(),
    val records: List<FocusRecord> = emptyList(),
    val guard: GuardConfig = GuardConfig(),
    val distractionLogs: List<DistractionLog> = emptyList(),
    val diagnostics: List<DiagnosticEntry> = emptyList()
)
