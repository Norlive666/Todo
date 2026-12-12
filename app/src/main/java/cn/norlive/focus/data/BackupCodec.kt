package cn.norlive.focus.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal object BackupCodec {
    fun encodeSpans(spans: List<FocusSpan>) = JSONArray().apply {
        spans.forEach { put(JSONArray().put(it.start).put(it.end)) }
    }

    private fun JSONObject.spans(): List<FocusSpan> {
        val a = optJSONArray("spans") ?: return emptyList()
        return readSpans(a)
    }

    fun readSpans(a: JSONArray): List<FocusSpan> {
        return List(a.length()) { i ->
            val pair = a.getJSONArray(i)
            FocusSpan(pair.getLong(0), pair.getLong(1))
        }.filter { it.start >= 0 && it.end > it.start }
    }

    private fun JSONObject.optionalId(key: String): String? =
        if (isNull(key)) null else optString(key, "").ifBlank { null }

    fun encode(state: AppState, includeHistory: Boolean = true): JSONObject = JSONObject().apply {
        put("schema", 3)
        put("settings", JSONObject().apply {
            put("focusMinutes", state.settings.focusMinutes)
            put("shortBreakMinutes", state.settings.shortBreakMinutes)
            put("longBreakMinutes", state.settings.longBreakMinutes)
            put("roundsBeforeLongBreak", state.settings.roundsBeforeLongBreak)
            put("autoAdvance", state.settings.autoAdvance)
            put("darkTheme", state.settings.darkTheme)
            put("themeHex", state.settings.themeHex)
            put("chartPalette", state.settings.chartPalette)
            put("countdownNotification", state.settings.countdownNotification)
            put("liveTimer", state.settings.liveTimer)
            put("finishedNotification", state.settings.finishedNotification)
            put("finishedVibration", state.settings.finishedVibration)
            put("finishedSound", state.settings.finishedSound)
            put("breakFinishedVibration", state.settings.breakFinishedVibration)
            put("breakFinishedSound", state.settings.breakFinishedSound)
            put("headphonesOnly", state.settings.headphonesOnly)
            put("goalMinutes", state.settings.goalMinutes)
            put("haptics", state.settings.haptics)
            put("ambient", state.settings.ambient)
            put("ambientVolume", state.settings.ambientVolume)
            put("cueVolume", state.settings.cueVolume)
            put("focusTone", state.settings.focusTone)
            put("breakTone", state.settings.breakTone)
            put("autoImmersive", state.settings.autoImmersive)
            put("keepAwake", state.settings.keepAwake)
        })
        put("timer", JSONObject().apply {
            put("mode", state.timer.mode.id)
            put("remainingSeconds", state.timer.remainingSeconds)
            put("totalSeconds", state.timer.totalSeconds)
            put("endTimeMillis", state.timer.endTimeMillis)
            put("startedAtMillis", state.timer.startedAtMillis)
            put("activeTaskId", state.timer.activeTaskId ?: JSONObject.NULL)
            put("activeTaskName", state.timer.activeTaskName)
            put("runningSince", state.timer.runningSince)
            put("activeCategory", state.timer.activeCategory)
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
                    put("category", t.category)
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
                put("category", r.category)
                put("stopwatch", r.stopwatch)
                put("spans", encodeSpans(r.spans))
            })
        }
    }

    fun decode(raw: String, history: String? = null): AppState? {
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
                    themeHex = normalizeTheme(sObj.optString("themeHex", "")) ?: DEFAULT_THEME,
                    chartPalette = sObj.optInt("chartPalette", 0).takeIf { it in 0..2 } ?: 0,
                    countdownNotification = sObj.optBoolean("countdownNotification", true),
                    liveTimer = sObj.optBoolean("liveTimer", true),
                    finishedNotification = sObj.optBoolean("finishedNotification", true),
                    finishedVibration = focusVib,
                    finishedSound = focusSnd,
                    breakFinishedVibration = sObj.optBoolean("breakFinishedVibration", focusVib),
                    breakFinishedSound = sObj.optBoolean("breakFinishedSound", focusSnd),
                    headphonesOnly = sObj.optBoolean("headphonesOnly", false),
                    goalMinutes = sObj.optInt("goalMinutes", 120).coerceIn(1, 1440),
                    haptics = sObj.optBoolean("haptics", true),
                    ambient = sObj.optString("ambient", "off").takeIf { it in listOf("white","brown","waves") } ?: "off",
                    ambientVolume = sObj.optInt("ambientVolume", 25).coerceIn(0,100),
                    cueVolume = sObj.optInt("cueVolume", 70).coerceIn(0,100),
                    focusTone = sObj.optInt("focusTone", 0).coerceIn(0, 3),
                    breakTone = sObj.optInt("breakTone", 1).coerceIn(0, 3),
                    autoImmersive = sObj.optBoolean("autoImmersive", false),
                    keepAwake = sObj.optBoolean("keepAwake", true)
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
                    totalSeconds = if (mode == TimerMode.STOPWATCH) 0 else tObj.optInt("totalSeconds", defDur).coerceAtLeast(1),
                    endTimeMillis = tObj.optLong("endTimeMillis", 0L),
                    startedAtMillis = tObj.optLong("startedAtMillis", 0L),
                    activeTaskId = tObj.optionalId("activeTaskId"),
                    activeTaskName = tObj.optString("activeTaskName", ""),
                    segmentMillis = if (mode == TimerMode.STOPWATCH) 0L else tObj.optLong("segmentMillis", tObj.optInt("remainingSeconds", defDur) * 1000L).coerceAtLeast(1L),
                    spans = tObj.spans(),
                    runningSince = tObj.optLong("runningSince", 0L),
                    activeCategory = tObj.optString("activeCategory", "未分类")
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
                            done = o.optBoolean("done", false),
                            category = o.optString("category", "未分类")
                        )
                    )
                }
            }

            val categories = tasks.associate { it.id to it.category }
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
                            spans = o.spans(),
                            category = o.optString("category", categories[o.optionalId("taskId")] ?: "未分类"),
                            stopwatch = o.optBoolean("stopwatch", false)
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
