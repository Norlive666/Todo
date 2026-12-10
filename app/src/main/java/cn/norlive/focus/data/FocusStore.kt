package cn.norlive.focus.data

import android.content.Context
import android.content.SharedPreferences
import cn.norlive.focus.timer.FocusSessionService
import cn.norlive.focus.timer.TimerAlarmReceiver
import cn.norlive.focus.timer.TimerAlertHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Single native source of truth for Focus (Pomodoro timer, tasks, statistics, and settings).
 */
object FocusStore {
    private const val PREF_NAME = "focus_v2_store"
    private const val KEY_STATE = "app_state_json"
    private const val MAX_FOCUS_RECORDS = 1000

    private val lock = Any()
    @Volatile
    private var initialized = false
    private lateinit var prefs: SharedPreferences

    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val appCtx = context.applicationContext
            prefs = appCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            _state.value = loadFromPrefs()
            initialized = true
        }
    }

    fun updateSettings(context: Context, transform: (TimerSettings) -> TimerSettings) {
        init(context)
        synchronized(lock) {
            val prev = _state.value
            val nextSettings = transform(prev.settings)
            var nextTimer = prev.timer
            if (!prev.timer.isStarted) {
                val dur = nextSettings.durationSeconds(prev.timer.mode)
                nextTimer = prev.timer.copy(remainingSeconds = dur, totalSeconds = dur)
            }
            commitState(prev.copy(settings = nextSettings, timer = nextTimer))
        }
        FocusSessionService.sync(context)
    }

    fun selectTask(context: Context, taskId: String?) {
        init(context)
        synchronized(lock) {
            val prev = _state.value
            commitState(prev.copy(selectedTaskId = taskId))
        }
    }

    fun upsertTask(
        context: Context,
        id: String?,
        name: String,
        estimatedPomodoros: Int
    ) {
        init(context)
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        val est = estimatedPomodoros.coerceIn(1, 99)
        synchronized(lock) {
            val prev = _state.value
            val list = prev.tasks.toMutableList()
            var selected = prev.selectedTaskId
            if (id == null) {
                val created = FocusTask(
                    id = UUID.randomUUID().toString().take(12),
                    name = trimmed,
                    estimatedPomodoros = est,
                    done = false
                )
                list.add(created)
                if (selected == null) selected = created.id
            } else {
                val idx = list.indexOfFirst { it.id == id }
                if (idx >= 0) {
                    list[idx] = list[idx].copy(
                        name = trimmed,
                        estimatedPomodoros = est
                    )
                }
            }
            commitState(prev.copy(tasks = list, selectedTaskId = selected))
        }
    }

    fun toggleTaskDone(context: Context, taskId: String, done: Boolean) {
        init(context)
        synchronized(lock) {
            val prev = _state.value
            val updated = prev.tasks.map { if (it.id == taskId) it.copy(done = done) else it }
            val nextSelected = if (done && prev.selectedTaskId == taskId) null else prev.selectedTaskId
            commitState(prev.copy(tasks = updated, selectedTaskId = nextSelected))
        }
    }

    fun deleteTask(context: Context, taskId: String) {
        init(context)
        synchronized(lock) {
            val prev = _state.value
            val updated = prev.tasks.filterNot { it.id == taskId }
            val nextSelected = if (prev.selectedTaskId == taskId) null else prev.selectedTaskId
            commitState(prev.copy(tasks = updated, selectedTaskId = nextSelected))
        }
    }

    fun switchMode(context: Context, mode: TimerMode) {
        init(context)
        synchronized(lock) {
            val prev = _state.value
            val dur = prev.settings.durationSeconds(mode)
            val nextTimer = TimerSnapshot(
                mode = mode,
                remainingSeconds = dur,
                totalSeconds = dur
            )
            commitState(prev.copy(timer = nextTimer))
        }
        TimerAlarmReceiver.cancelAlarm(context)
        FocusSessionService.sync(context)
    }

    fun startTimer(context: Context) {
        init(context)
        val endMillis: Long
        synchronized(lock) {
            val prev = _state.value
            if (prev.timer.isRunning) return
            val now = System.currentTimeMillis()
            val dur = prev.timer.remainingSeconds.coerceAtLeast(1)
            val total = if (prev.timer.isStarted) prev.timer.totalSeconds.coerceAtLeast(dur) else dur
            val chosenTask = prev.tasks.firstOrNull {
                it.id == (if (prev.timer.isStarted) prev.timer.activeTaskId else prev.selectedTaskId)
            }
            endMillis = now + dur * 1000L
            val nextTimer = prev.timer.copy(
                remainingSeconds = dur,
                totalSeconds = total,
                endTimeMillis = endMillis,
                startedAtMillis = if (prev.timer.isStarted) prev.timer.startedAtMillis else now,
                activeTaskId = chosenTask?.id ?: prev.timer.activeTaskId,
                activeTaskName = chosenTask?.name ?: prev.timer.activeTaskName
            )
            commitState(prev.copy(timer = nextTimer))
        }
        TimerAlertHelper.createChannels(context)
        TimerAlarmReceiver.scheduleAlarm(context, endMillis)
        FocusSessionService.startOrUpdate(context)
    }

    fun pauseTimer(context: Context) {
        init(context)
        synchronized(lock) {
            val prev = _state.value
            if (!prev.timer.isRunning) return
            val left = prev.timer.liveRemainingSeconds()
            val nextTimer = prev.timer.copy(
                remainingSeconds = left.coerceAtLeast(1),
                endTimeMillis = 0L
            )
            commitState(prev.copy(timer = nextTimer))
        }
        TimerAlarmReceiver.cancelAlarm(context)
        FocusSessionService.sync(context)
    }

    fun resetTimer(context: Context) {
        init(context)
        synchronized(lock) {
            val prev = _state.value
            val dur = prev.settings.durationSeconds(prev.timer.mode)
            val nextTimer = TimerSnapshot(
                mode = prev.timer.mode,
                remainingSeconds = dur,
                totalSeconds = dur
            )
            commitState(prev.copy(timer = nextTimer))
        }
        TimerAlarmReceiver.cancelAlarm(context)
        FocusSessionService.sync(context)
    }

    /**
     * Atomically completes the timer if still running and due.
     * Safe to invoke from both FocusSessionService and TimerAlarmReceiver.
     */
    fun completeTimerIfDue(context: Context, expectedEndMillis: Long = -1L): Boolean {
        init(context)
        val completedMode: TimerMode
        val alertSettings: TimerSettings
        var autoStartedEnd = 0L

        synchronized(lock) {
            val prev = _state.value
            val timer = prev.timer
            val now = System.currentTimeMillis()
            if (!timer.isRunning) return false
            if (expectedEndMillis > 0L && timer.endTimeMillis != expectedEndMillis) return false
            if (timer.endTimeMillis > now + 500L) return false

            completedMode = timer.mode
            alertSettings = prev.settings

            var nextRecords = prev.records
            var nextCycle = prev.cycleCount
            val nextMode: TimerMode

            if (completedMode == TimerMode.FOCUS) {
                val record = FocusRecord(
                    taskId = timer.activeTaskId,
                    taskName = timer.activeTaskName.ifBlank { "自由专注" },
                    startMillis = if (timer.startedAtMillis > 0L) timer.startedAtMillis else (timer.endTimeMillis - timer.totalSeconds * 1000L),
                    endMillis = timer.endTimeMillis,
                    durationSeconds = timer.totalSeconds
                )
                nextRecords = (prev.records + record).takeLast(MAX_FOCUS_RECORDS)
                nextCycle = prev.cycleCount + 1
                nextMode = if (nextCycle % prev.settings.roundsBeforeLongBreak.coerceAtLeast(1) == 0) {
                    TimerMode.LONG_BREAK
                } else {
                    TimerMode.SHORT_BREAK
                }
            } else {
                nextMode = TimerMode.FOCUS
            }

            val nextDur = prev.settings.durationSeconds(nextMode)
            val chosenTask = prev.tasks.firstOrNull { it.id == prev.selectedTaskId && !it.done }

            val nextTimer = if (prev.settings.autoAdvance) {
                autoStartedEnd = now + nextDur * 1000L
                TimerSnapshot(
                    mode = nextMode,
                    remainingSeconds = nextDur,
                    totalSeconds = nextDur,
                    endTimeMillis = autoStartedEnd,
                    startedAtMillis = now,
                    activeTaskId = if (nextMode == TimerMode.FOCUS) chosenTask?.id else null,
                    activeTaskName = if (nextMode == TimerMode.FOCUS) chosenTask?.name.orEmpty() else ""
                )
            } else {
                TimerSnapshot(
                    mode = nextMode,
                    remainingSeconds = nextDur,
                    totalSeconds = nextDur
                )
            }

            commitState(
                prev.copy(
                    timer = nextTimer,
                    cycleCount = nextCycle,
                    records = nextRecords
                )
            )
        }

        TimerAlarmReceiver.cancelAlarm(context)
        TimerAlertHelper.notifyTimerFinished(
            context = context,
            wasFocus = completedMode == TimerMode.FOCUS,
            settings = alertSettings
        )
        if (autoStartedEnd > 0L) {
            TimerAlarmReceiver.scheduleAlarm(context, autoStartedEnd)
            FocusSessionService.startOrUpdate(context)
        } else {
            FocusSessionService.sync(context)
        }
        return true
    }

    fun buildFocusCsv(records: List<FocusRecord>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
        val sb = StringBuilder("\uFEFF任务名称,开始时间,完成时间,专注时长（秒）,专注时长（分钟）\r\n")
        for (r in records) {
            val mins = String.format(Locale.US, "%.2f", r.durationSeconds / 60.0)
            sb.append(csvEscape(r.taskName)).append(',')
                .append(csvEscape(fmt.format(Date(r.startMillis)))).append(',')
                .append(csvEscape(fmt.format(Date(r.endMillis)))).append(',')
                .append(r.durationSeconds).append(',')
                .append(mins).append("\r\n")
        }
        return sb.toString()
    }

    fun startOfDaysAgo(daysBack: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (daysBack > 0) cal.add(Calendar.DAY_OF_YEAR, -daysBack)
        return cal.timeInMillis
    }

    private fun csvEscape(raw: String): String {
        val guarded = if (raw.isNotEmpty() && raw[0] in charArrayOf('=', '+', '-', '@', '\t', '\r', '\n')) {
            "'$raw"
        } else {
            raw
        }
        return "\"" + guarded.replace("\"", "\"\"") + "\""
    }

    private fun commitState(next: AppState) {
        _state.value = next
        saveStateToPrefs(next)
    }

    private fun saveStateToPrefs(state: AppState) {
        val root = JSONObject().apply {
            put("settings", JSONObject().apply {
                put("focusMinutes", state.settings.focusMinutes)
                put("shortBreakMinutes", state.settings.shortBreakMinutes)
                put("longBreakMinutes", state.settings.longBreakMinutes)
                put("roundsBeforeLongBreak", state.settings.roundsBeforeLongBreak)
                put("autoAdvance", state.settings.autoAdvance)
                put("darkTheme", state.settings.darkTheme)
                put("countdownNotification", state.settings.countdownNotification)
                put("finishedNotification", state.settings.finishedNotification)
                put("finishedVibration", state.settings.finishedVibration)
                put("finishedSound", state.settings.finishedSound)
            })
            put("timer", JSONObject().apply {
                put("mode", state.timer.mode.id)
                put("remainingSeconds", state.timer.remainingSeconds)
                put("totalSeconds", state.timer.totalSeconds)
                put("endTimeMillis", state.timer.endTimeMillis)
                put("startedAtMillis", state.timer.startedAtMillis)
                put("activeTaskId", state.timer.activeTaskId ?: JSONObject.NULL)
                put("activeTaskName", state.timer.activeTaskName)
            })
            put("cycleCount", state.cycleCount)
            put("selectedTaskId", state.selectedTaskId ?: JSONObject.NULL)
            put("tasks", JSONArray().apply {
                state.tasks.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("name", t.name)
                        put("estimatedPomodoros", t.estimatedPomodoros)
                        put("done", t.done)
                    })
                }
            })
            put("records", JSONArray().apply {
                state.records.forEach { r ->
                    put(JSONObject().apply {
                        put("taskId", r.taskId ?: JSONObject.NULL)
                        put("taskName", r.taskName)
                        put("startMillis", r.startMillis)
                        put("endMillis", r.endMillis)
                        put("durationSeconds", r.durationSeconds)
                    })
                }
            })
        }
        prefs.edit().putString(KEY_STATE, root.toString()).apply()
    }

    private fun loadFromPrefs(): AppState {
        val raw = prefs.getString(KEY_STATE, null) ?: return AppState()
        return try {
            val root = JSONObject(raw)
            val sObj = root.optJSONObject("settings")
            val settings = if (sObj != null) {
                TimerSettings(
                    focusMinutes = sObj.optInt("focusMinutes", 25).coerceIn(1, 180),
                    shortBreakMinutes = sObj.optInt("shortBreakMinutes", 5).coerceIn(1, 60),
                    longBreakMinutes = sObj.optInt("longBreakMinutes", 15).coerceIn(1, 120),
                    roundsBeforeLongBreak = sObj.optInt("roundsBeforeLongBreak", 4).coerceIn(1, 12),
                    autoAdvance = sObj.optBoolean("autoAdvance", false),
                    darkTheme = sObj.optBoolean("darkTheme", false),
                    countdownNotification = sObj.optBoolean("countdownNotification", true),
                    finishedNotification = sObj.optBoolean("finishedNotification", true),
                    finishedVibration = sObj.optBoolean("finishedVibration", true),
                    finishedSound = sObj.optBoolean("finishedSound", false)
                )
            } else {
                TimerSettings()
            }

            val tObj = root.optJSONObject("timer")
            val timer = if (tObj != null) {
                val mode = TimerMode.fromId(tObj.optString("mode", "focus"))
                val defDur = settings.durationSeconds(mode)
                TimerSnapshot(
                    mode = mode,
                    remainingSeconds = tObj.optInt("remainingSeconds", defDur).coerceAtLeast(0),
                    totalSeconds = tObj.optInt("totalSeconds", defDur).coerceAtLeast(1),
                    endTimeMillis = tObj.optLong("endTimeMillis", 0L),
                    startedAtMillis = tObj.optLong("startedAtMillis", 0L),
                    activeTaskId = tObj.optString("activeTaskId", "").ifEmpty { null },
                    activeTaskName = tObj.optString("activeTaskName", "")
                )
            } else {
                TimerSnapshot(
                    remainingSeconds = settings.durationSeconds(TimerMode.FOCUS),
                    totalSeconds = settings.durationSeconds(TimerMode.FOCUS)
                )
            }

            val tasks = mutableListOf<FocusTask>()
            val tasksArr = root.optJSONArray("tasks")
            if (tasksArr != null) {
                for (i in 0 until tasksArr.length()) {
                    val o = tasksArr.optJSONObject(i) ?: continue
                    tasks.add(
                        FocusTask(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            estimatedPomodoros = o.optInt("estimatedPomodoros", 1).coerceIn(1, 99),
                            done = o.optBoolean("done", false)
                        )
                    )
                }
            }

            val records = mutableListOf<FocusRecord>()
            val recArr = root.optJSONArray("records")
            if (recArr != null) {
                for (i in 0 until recArr.length()) {
                    val o = recArr.optJSONObject(i) ?: continue
                    records.add(
                        FocusRecord(
                            taskId = o.optString("taskId", "").ifEmpty { null },
                            taskName = o.optString("taskName", "自由专注"),
                            startMillis = o.optLong("startMillis", 0L),
                            endMillis = o.optLong("endMillis", 0L),
                            durationSeconds = o.optInt("durationSeconds", 0)
                        )
                    )
                }
            }

            AppState(
                settings = settings,
                timer = timer,
                cycleCount = root.optInt("cycleCount", 0),
                selectedTaskId = root.optString("selectedTaskId", "").ifEmpty { null },
                tasks = tasks,
                records = records
            )
        } catch (_: JSONException) {
            AppState()
        }
    }
}
