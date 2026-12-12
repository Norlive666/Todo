package cn.norlive.focus.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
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
    private lateinit var repository: FocusRepository
    private lateinit var app: Context
    private val commands = Executors.newSingleThreadExecutor()
    private val main by lazy { Handler(Looper.getMainLooper()) }
    val ready = MutableStateFlow(false)
    val error = MutableStateFlow(false)

    fun execute(context: Context, finished: () -> Unit = {}, command: (Context) -> Unit) {
        val ctx = context.applicationContext
        commands.execute {
            try {
                init(ctx)
                command(ctx)
                error.value = false
            } catch (e: Exception) {
                android.util.Log.e("FocusStore", "Command failed", e)
                error.value = true
                main.post { android.widget.Toast.makeText(ctx, "操作失败，请检查存储空间并重试", android.widget.Toast.LENGTH_LONG).show() }
            } finally {
                finished()
            }
        }
    }

    private val _state = MutableStateFlow(AppState())
    val state: StateFlow<AppState> = _state.asStateFlow()

    fun init(context: Context) {
        if (initialized) return
        synchronized(lock) {
            if (initialized) return
            val appCtx = context.applicationContext
            app = appCtx
            repository = FocusRepository(app)
            _state.value = repository.load {
                val prefs = app.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                val raw = prefs.getString(KEY_STATE, null)
                if (raw == null) AppState()
                else {
                    val history = prefs.getString(KEY_HISTORY, null)
                    val old = checkNotNull(BackupCodec.decode(raw, history))
                    val root = JSONObject(raw)
                    val rows = history?.let { JSONArray(it) } ?: root.optJSONArray("records")
                    check(old.records.size == (rows?.length() ?: 0))
                    check(old.tasks.size == (root.optJSONArray("tasks")?.length() ?: 0))
                    old
                }
            }
            initialized = true
            ready.value = true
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
        TimerAlarmReceiver.reconcile(context)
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
        estimatedPomodoros: Int,
        category: String = "未分类"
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
                    category = category,
                    done = false
                )
                list.add(created)
                if (selected == null) selected = created.id
            } else {
                val idx = list.indexOfFirst { it.id == id }
                if (idx >= 0) {
                    list[idx] = list[idx].copy(
                        name = trimmed,
                        estimatedPomodoros = est,
                        category = category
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
            val dur = if (prev.timer.isStopwatch) 0 else prev.timer.remainingSeconds.coerceAtLeast(1)
            val total = if (prev.timer.isStarted) prev.timer.totalSeconds.coerceAtLeast(dur) else dur
            val chosenTask = prev.tasks.firstOrNull { !it.done && it.id == prev.selectedTaskId }
                ?.takeIf { prev.timer.mode.isWork && !prev.timer.isStarted }
            val segment = if (prev.timer.isStarted) prev.timer.segmentMillis else dur * 1000L
            endMillis = if (prev.timer.isStopwatch) 0L else now + segment
            val nextTimer = prev.timer.copy(
                remainingSeconds = dur,
                totalSeconds = total,
                endTimeMillis = endMillis,
                runningSince = if (prev.timer.isStopwatch) now else 0,
                activeCategory = chosenTask?.category ?: prev.timer.activeCategory,
                segmentMillis = segment,
                startedAtMillis = if (prev.timer.isStarted) prev.timer.startedAtMillis else now,
                activeTaskId = chosenTask?.id ?: prev.timer.activeTaskId,
                activeTaskName = chosenTask?.name ?: prev.timer.activeTaskName
            )
            commitState(prev.copy(timer = nextTimer))
        }
        TimerAlertHelper.createChannels(context)
        if (endMillis > 0) TimerAlarmReceiver.scheduleAlarm(context, endMillis)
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

    // Called on the serial command queue by TimerAlarmReceiver.
    internal fun extendTimer(context: Context) {
        val end = synchronized(lock) {
            val prev = _state.value
            val next = prev.timer.extendedAt(System.currentTimeMillis()) ?: return
            commitState(prev.copy(timer = next))
            next.endTimeMillis
        }
        try {
            TimerAlarmReceiver.scheduleAlarm(context, end)
        } finally {
            FocusSessionService.sync(context)
        }
    }

    internal fun skipBreak(context: Context) {
        finishPhase(context, _state.value.timer.endTimeMillis, skipRest = true)
    }

    fun finishStopwatch(context: Context) {
        init(context)
        synchronized(lock) {
            val prev = _state.value
            val record = prev.timer.finishStopwatch(System.currentTimeMillis()) ?: return
            val idle = TimerSnapshot(TimerMode.STOPWATCH, 0, 0)
            commitState(prev.copy(timer = idle, records = prev.records + record))
        }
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
    fun completeTimerIfDue(context: Context, expectedEndMillis: Long = -1L): Boolean =
        finishPhase(context, expectedEndMillis, skipRest = false)

    private fun finishPhase(context: Context, expectedEndMillis: Long, skipRest: Boolean): Boolean {
        init(context)
        val completedMode: TimerMode
        val alertSettings: TimerSettings
        var autoStartedEnd = 0L

        synchronized(lock) {
            val prev = _state.value
            val timer = prev.timer
            val now = System.currentTimeMillis()
            if (skipRest) {
                if (!timer.isRunning || timer.mode.isWork || timer.endTimeMillis != expectedEndMillis) return false
            } else if (!timer.due(now, expectedEndMillis)) return false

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
                    spans = timer.activeThrough(timer.endTimeMillis),
                    category = timer.activeCategory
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
                    activeCategory = chosenTask?.category ?: "未分类",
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

        // State is already durable. Update or remove the ongoing notification even
        // when an alarm provider or an individual reminder fails.
        if (!skipRest) main.post {
            runCatching {
                TimerAlertHelper.notifyTimerFinished(context, completedMode == TimerMode.FOCUS, alertSettings)
            }.onFailure { android.util.Log.e("FocusStore", "Alert failed", it) }
        }
        try {
            if (autoStartedEnd > 0L) TimerAlarmReceiver.scheduleAlarm(context, autoStartedEnd)
            else TimerAlarmReceiver.cancelAlarm(context)
        } finally {
            FocusSessionService.sync(context)
        }
        return true
    }

    fun buildFocusCsv(records: List<FocusRecord>): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
        val sb = StringBuilder("\uFEFF任务名称,开始时间,完成时间,专注时长（秒）,专注时长（分钟）,分类,模式\r\n")
        for (r in records) {
            val mins = String.format(Locale.US, "%.2f", r.durationSeconds / 60.0)
            sb.append(csvEscape(r.taskName)).append(',')
                .append(csvEscape(fmt.format(Date(r.startMillis)))).append(',')
                .append(csvEscape(fmt.format(Date(r.endMillis)))).append(',')
                .append(r.durationSeconds).append(',')
                .append(mins).append(',').append(csvEscape(r.category)).append(',')
                .append(if (r.stopwatch) "正计时" else "番茄").append("\r\n")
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
                    durationSeconds = secs,
                    category = cols.getOrNull(5)?.let { csvUnescape(it) } ?: "未分类",
                    stopwatch = cols.getOrNull(6) == "正计时"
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

    fun exportBackupJson(): String = BackupCodec.encode(_state.value).toString(2)

    fun importBackupJson(context: Context, jsonContent: String): ImportResult {
        init(context)
        val root = JSONObject(jsonContent)
        require(root.optJSONObject("settings") != null && root.optJSONArray("records") != null &&
            root.optJSONArray("tasks") != null && root.optInt("schema", 1) in 1..3)
        val parsed = BackupCodec.decode(jsonContent) ?: throw IllegalArgumentException("备份文件格式无效")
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
        TimerAlarmReceiver.reconcile(context)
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
        repository.save(_state.value, next)
        _state.value = next
        runCatching { cn.norlive.focus.widget.FocusWidget.refresh(app, next) }
    }
}
