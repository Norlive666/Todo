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
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Single native source of truth for Focus (Pomodoro timer, tasks, statistics, settings,
 * CSV export/import, and full JSON backup/restore).
 */
object FocusStore {
    private const val PREF_NAME = "focus_v2_store"
    private const val KEY_STATE = "app_state_json"
    private const val KEY_HISTORY = "history_v1"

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
            val chosenTask = prev.tasks.firstOrNull { !it.done && it.id == prev.selectedTaskId }
                ?.takeIf { prev.timer.mode == TimerMode.FOCUS && !prev.timer.isStarted }
            val segment = if (prev.timer.isStarted) prev.timer.segmentMillis else dur * 1000L
            endMillis = now + segment
            val nextTimer = prev.timer.copy(
                remainingSeconds = dur,
                totalSeconds = total,
                endTimeMillis = endMillis,
                segmentMillis = segment,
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
            val now = System.currentTimeMillis()
            if (prev.timer.due(now)) {
                completeTimerIfDue(context, prev.timer.endTimeMillis)
                return
            }
            val nextTimer = prev.timer.pausedAt(now)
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
            if (!timer.due(now, expectedEndMillis)) return false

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
                    durationSeconds = timer.totalSeconds,
                    spans = timer.activeThrough(timer.endTimeMillis)
                )
                nextRecords = (prev.records + record)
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

    /** Pure CSV parser supporting Focus exported CSV files (BOM, RFC-4180 quotes, formula unescaping). */
    fun parseFocusCsv(csvContent: String): List<FocusRecord> {
        val cleaned = csvContent.removePrefix("\uFEFF")
        val lines = splitCsvRecords(cleaned)
        if (lines.isEmpty()) return emptyList()

        val formats = listOf(
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA),
            SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.CHINA),
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA)
        )
        val parsed = mutableListOf<FocusRecord>()
        for ((index, cols) in lines.withIndex()) {
            if (cols.size < 4) continue
            val rawName = csvUnescape(cols[0]).trim()
            if (index == 0 && (rawName == "任务名称" || rawName.equals("taskName", ignoreCase = true))) {
                continue
            }
            val startMs = parseDateTime(csvUnescape(cols[1]).trim(), formats) ?: continue
            val endMs = parseDateTime(csvUnescape(cols[2]).trim(), formats) ?: continue
            val secs = csvUnescape(cols[3]).trim().toIntOrNull()
                ?: ((endMs - startMs) / 1000L).toInt().coerceAtLeast(1)
            if (secs <= 0 || endMs <= 0L || endMs <= startMs) continue
            parsed.add(
                FocusRecord(
                    taskId = null,
                    taskName = rawName.ifBlank { "自由专注" },
                    startMillis = startMs,
                    endMillis = endMs,
                    durationSeconds = secs
                )
            )
        }
        return parsed
    }

    fun importFocusCsv(context: Context, csvContent: String): ImportResult {
        init(context)
        val incoming = parseFocusCsv(csvContent)
        if (incoming.isEmpty()) return ImportResult(0, 0)

        var imported = 0
        var skipped = 0
        synchronized(lock) {
            val prev = _state.value
            val existingKeys = prev.records.map { recordDedupKey(it) }.toHashSet()
            val taskIdByName = prev.tasks.groupBy { it.name }.mapValues { it.value.singleOrNull()?.id }
            val merged = prev.records.toMutableList()
            for (rec in incoming) {
                val linked = if (rec.taskId == null && rec.taskName != "自由专注") {
                    rec.copy(taskId = taskIdByName[rec.taskName])
                } else {
                    rec
                }
                val key = recordDedupKey(linked)
                if (existingKeys.add(key)) {
                    merged.add(linked)
                    imported++
                } else {
                    skipped++
                }
            }
            if (imported > 0) {
                val sorted = merged.sortedBy { it.endMillis }
                commitState(prev.copy(records = sorted))
            }
        }
        return ImportResult(importedRecords = imported, skippedDuplicates = skipped)
    }

    fun exportBackupJson(): String = serializeState(_state.value).toString(2)

    fun importBackupJson(context: Context, jsonContent: String): ImportResult {
        init(context)
        val root = JSONObject(jsonContent)
        require(root.optJSONObject("settings") != null && root.optJSONArray("records") != null &&
            root.optJSONArray("tasks") != null && root.optInt("schema", 1) in 1..2)
        val parsed = deserializeState(jsonContent) ?: throw IllegalArgumentException("备份文件格式无效")
        require(parsed.records.size == root.getJSONArray("records").length() &&
            parsed.tasks.size == root.getJSONArray("tasks").length() &&
            parsed.tasks.distinctBy { it.id }.size == parsed.tasks.size &&
            parsed.records.all { r -> r.startMillis >= 0 && r.startMillis < r.endMillis &&
                r.spans.all { it.start >= r.startMillis && it.end <= r.endMillis } })
        var importedRecords = 0
        var skippedRecords = 0
        var importedTasks = 0

        synchronized(lock) {
            val prev = _state.value
            val merged = mergeTasks(prev.tasks, parsed.tasks)
            val mergedTasks = merged.tasks
            importedTasks = mergedTasks.size - prev.tasks.size
            val known = mergedTasks.map { it.id }.toSet()
            val byName = mergedTasks.groupBy { it.name }
            val existingKeys = prev.records.map { recordDedupKey(it) }.toHashSet()
            val mergedRecords = prev.records.toMutableList()
            for (r in parsed.records) {
                val linkedId = r.taskId?.let { id ->
                    merged.idMap[id] ?: id.takeIf { it in known } ?: byName[r.taskName]?.singleOrNull()?.id
                }
                val key = recordDedupKey(r)
                if (existingKeys.add(key)) {
                    mergedRecords.add(r.copy(taskId = linkedId))
                    importedRecords++
                } else {
                    skippedRecords++
                }
            }

            val nextSettings = parsed.settings
            val nextTimer = if (prev.timer.isStarted) {
                prev.timer
            } else {
                val dur = nextSettings.durationSeconds(prev.timer.mode)
                prev.timer.copy(remainingSeconds = dur, totalSeconds = dur)
            }
            commitState(
                prev.copy(
                    settings = nextSettings,
                    timer = nextTimer,
                    cycleCount = maxOf(prev.cycleCount, parsed.cycleCount),
                    selectedTaskId = prev.selectedTaskId ?: parsed.selectedTaskId?.let { merged.idMap[it] },
                    tasks = mergedTasks,
                    records = mergedRecords.sortedBy { it.endMillis }
                )
            )
        }
        FocusSessionService.sync(context)
        return ImportResult(
            importedRecords = importedRecords,
            skippedDuplicates = skippedRecords,
            importedTasks = importedTasks
        )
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

    private fun recordDedupKey(r: FocusRecord): String {
        // Round to whole seconds so CSV (1s precision) matches native millisecond records seamlessly.
        val startSec = r.startMillis / 1000L
        val endSec = r.endMillis / 1000L
        return "${r.taskName}|$startSec|$endSec|${r.durationSeconds}"
    }

    private fun parseDateTime(value: String, formats: List<SimpleDateFormat>): Long? {
        if (value.isEmpty()) return null
        for (fmt in formats) {
            try {
                val parsed = fmt.parse(value)
                if (parsed != null) return parsed.time
            } catch (_: ParseException) {
                // Try next format
            }
        }
        return null
    }

    private fun splitCsvRecords(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        row.add(field.toString())
                        field.clear()
                    }
                    '\r' -> {
                        // Skip CR, handle on LF
                    }
                    '\n' -> {
                        row.add(field.toString())
                        field.clear()
                        if (row.any { it.isNotBlank() }) rows.add(row)
                        row = mutableListOf()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotBlank() }) rows.add(row)
        }
        return rows
    }

    private fun csvEscape(raw: String): String {
        val guarded = if (raw.isNotEmpty() && raw[0] in charArrayOf('=', '+', '-', '@', '\t', '\r', '\n')) {
            "'$raw"
        } else {
            raw
        }
        return "\"" + guarded.replace("\"", "\"\"") + "\""
    }

    private fun csvUnescape(value: String): String {
        return if (value.length >= 2 && value[0] == '\'' && value[1] in charArrayOf('=', '+', '-', '@', '\t', '\r', '\n')) {
            value.substring(1)
        } else {
            value
        }
    }

    private fun commitState(next: AppState) {
        val writeHistory = next.records !== _state.value.records || !prefs.contains(KEY_HISTORY)
        val editor = prefs.edit().putString(KEY_STATE, serializeState(next, false).toString())
        if (writeHistory) editor.putString(KEY_HISTORY, serializeRecords(next.records).toString())
        editor.apply()
        _state.value = next
    }

    private fun encodeSpans(spans: List<FocusSpan>) = JSONArray().apply {
        spans.forEach { put(JSONArray().put(it.start).put(it.end)) }
    }

    private fun JSONObject.spans(): List<FocusSpan> {
        val a = optJSONArray("spans") ?: return emptyList()
        return List(a.length()) { i ->
            val pair = a.getJSONArray(i)
            FocusSpan(pair.getLong(0), pair.getLong(1))
        }.filter { it.start >= 0 && it.end > it.start }
    }

    private fun JSONObject.optionalId(key: String): String? =
        if (isNull(key)) null else optString(key, "").ifBlank { null }

    private fun serializeState(state: AppState, includeHistory: Boolean = true): JSONObject = JSONObject().apply {
        put("schema", 2)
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
            put("breakFinishedVibration", state.settings.breakFinishedVibration)
            put("breakFinishedSound", state.settings.breakFinishedSound)
            put("headphonesOnly", state.settings.headphonesOnly)
        })
        put("timer", JSONObject().apply {
            put("mode", state.timer.mode.id)
            put("remainingSeconds", state.timer.remainingSeconds)
            put("totalSeconds", state.timer.totalSeconds)
            put("endTimeMillis", state.timer.endTimeMillis)
            put("startedAtMillis", state.timer.startedAtMillis)
            put("activeTaskId", state.timer.activeTaskId ?: JSONObject.NULL)
            put("activeTaskName", state.timer.activeTaskName)
            put("segmentMillis", state.timer.segmentMillis)
            put("spans", encodeSpans(state.timer.spans))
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
        if (includeHistory) put("records", serializeRecords(state.records))
    }

    private fun serializeRecords(records: List<FocusRecord>) = JSONArray().apply {
        records.forEach { r ->
            put(JSONObject().apply {
                put("taskId", r.taskId ?: JSONObject.NULL)
                put("taskName", r.taskName)
                put("startMillis", r.startMillis)
                put("endMillis", r.endMillis)
                put("durationSeconds", r.durationSeconds)
                put("spans", encodeSpans(r.spans))
            })
        }
    }

    private fun loadFromPrefs(): AppState {
        val raw = prefs.getString(KEY_STATE, null) ?: return AppState()
        return deserializeState(raw, prefs.getString(KEY_HISTORY, null)) ?: AppState()
    }

    private fun deserializeState(raw: String, history: String? = null): AppState? {
        return try {
            val root = JSONObject(raw)
            val sObj = root.optJSONObject("settings")
            val settings = if (sObj != null) {
                val focusVib = sObj.optBoolean("finishedVibration", true)
                val focusSnd = sObj.optBoolean("finishedSound", false)
                TimerSettings(
                    focusMinutes = sObj.optInt("focusMinutes", 25).coerceIn(1, 180),
                    shortBreakMinutes = sObj.optInt("shortBreakMinutes", 5).coerceIn(1, 60),
                    longBreakMinutes = sObj.optInt("longBreakMinutes", 15).coerceIn(1, 120),
                    roundsBeforeLongBreak = sObj.optInt("roundsBeforeLongBreak", 4).coerceIn(1, 12),
                    autoAdvance = sObj.optBoolean("autoAdvance", false),
                    darkTheme = sObj.optBoolean("darkTheme", false),
                    countdownNotification = sObj.optBoolean("countdownNotification", true),
                    finishedNotification = sObj.optBoolean("finishedNotification", true),
                    finishedVibration = focusVib,
                    finishedSound = focusSnd,
                    breakFinishedVibration = sObj.optBoolean("breakFinishedVibration", focusVib),
                    breakFinishedSound = sObj.optBoolean("breakFinishedSound", focusSnd),
                    headphonesOnly = sObj.optBoolean("headphonesOnly", false)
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
                    activeTaskId = tObj.optionalId("activeTaskId"),
                    activeTaskName = tObj.optString("activeTaskName", ""),
                    segmentMillis = tObj.optLong("segmentMillis", tObj.optInt("remainingSeconds", defDur) * 1000L).coerceAtLeast(1L),
                    spans = tObj.spans()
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
                    val id = o.optString("id")
                    val name = o.optString("name")
                    if (id.isBlank() || name.isBlank()) continue
                    tasks.add(
                        FocusTask(
                            id = id,
                            name = name,
                            estimatedPomodoros = o.optInt("estimatedPomodoros", 1).coerceIn(1, 99),
                            done = o.optBoolean("done", false)
                        )
                    )
                }
            }

            val records = mutableListOf<FocusRecord>()
            val recArr = history?.let { JSONArray(it) } ?: root.optJSONArray("records")
            if (recArr != null) {
                for (i in 0 until recArr.length()) {
                    val o = recArr.optJSONObject(i) ?: continue
                    val endMs = o.optLong("endMillis", 0L)
                    val dur = o.optInt("durationSeconds", 0)
                    if (endMs <= 0L || dur <= 0) continue
                    records.add(
                        FocusRecord(
                            taskId = o.optionalId("taskId"),
                            taskName = o.optString("taskName", "自由专注"),
                            startMillis = o.optLong("startMillis", endMs - dur * 1000L),
                            endMillis = endMs,
                            durationSeconds = dur,
                            spans = o.spans()
                        )
                    )
                }
            }

            AppState(
                settings = settings,
                timer = timer,
                cycleCount = root.optInt("cycleCount", 0),
                selectedTaskId = root.optionalId("selectedTaskId"),
                tasks = tasks,
                records = records
            )
        } catch (_: JSONException) {
            null
        }
    }
}
