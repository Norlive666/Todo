package cn.norlive.focus.data

import cn.norlive.focus.timer.Deadline

data class FocusSpan(val start: Long, val end: Long)

fun TimerSnapshot.due(now: Long, expected: Long = -1L): Boolean =
    Deadline.action(isRunning, isStopwatch, endTimeMillis, expected, now) == Deadline.Action.COMPLETE

fun TimerSnapshot.activeThrough(now: Long): List<FocusSpan> {
    if (isStopwatch) return if (runningSince > 0 && now > runningSince)
        spans + FocusSpan(runningSince, now) else spans
    val from = endTimeMillis - segmentMillis
    val until = minOf(now, endTimeMillis)
    return if (isRunning && until > from) spans + FocusSpan(from, until) else spans
}

fun TimerSnapshot.pausedAt(now: Long): TimerSnapshot {
    if (isStopwatch) {
        require(isRunning)
        return copy(spans = activeThrough(now), runningSince = 0)
    }
    require(isRunning && now < endTimeMillis)
    val left = (endTimeMillis - now).coerceAtMost(segmentMillis)
    return copy(remainingSeconds = ((left + 999) / 1000).toInt(),
        endTimeMillis = 0, segmentMillis = left, spans = activeThrough(now))
}

// Legacy backups/CSV have no pause positions. Allocate their recorded duration
// over the observed window, never counting more time than the stored duration.
fun FocusRecord.secondsIn(from: Long, until: Long): Double {
    if (endMillis <= from || startMillis >= until || until <= from) return 0.0
    if (startMillis >= from && endMillis <= until) return durationSeconds.toDouble()
    val intervals = spans.ifEmpty { listOf(FocusSpan(startMillis, endMillis)) }
    val elapsed = intervals.sumOf { it.end - it.start }
    if (elapsed <= 0) return 0.0
    val overlap = intervals.sumOf { (minOf(it.end, until) - maxOf(it.start, from)).coerceAtLeast(0L) }
    return durationSeconds.toDouble() * overlap / elapsed
}

data class TaskMerge(val tasks: List<FocusTask>, val idMap: Map<String, String>)

fun mergeTasks(local: List<FocusTask>, incoming: List<FocusTask>): TaskMerge {
    val tasks = local.toMutableList()
    val ids = local.map { it.id }.toMutableSet()
    val byName = local.groupBy { it.name to it.category }
    val map = mutableMapOf<String, String>()
    val used = incoming.map { it.id }.filter { it in ids }.toMutableSet()
    for (task in incoming) {
        val match = byName[task.name to task.category]?.singleOrNull()?.id
        val id = when {
            task.id in ids -> task.id
            match != null && match !in used -> match
            else -> {
                tasks.add(task)
                ids.add(task.id)
                task.id
            }
        }
        used.add(id)
        map[task.id] = id
    }
    return TaskMerge(tasks, map)
}

fun AppState.useForegroundTimer() = timer.isRunning && (settings.countdownNotification || needsAmbient())

fun TimerSnapshot.elapsedMillis(now: Long): Long = spans.sumOf { it.end - it.start } +
    if (isStopwatch && runningSince > 0L) (now - runningSince).coerceAtLeast(0) else 0L

fun TimerSnapshot.displaySeconds(now: Long): Int = if (isStopwatch)
    (elapsedMillis(now) / 1000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
else liveRemainingSeconds(now)

fun TimerSnapshot.finishStopwatch(now: Long): FocusRecord? {
    if (!isStopwatch || !isStarted) return null
    val active = activeThrough(now)
    val seconds = displaySeconds(now)
    if (seconds < 1 || active.isEmpty()) return null
    return FocusRecord(activeTaskId, activeTaskName.ifBlank { "自由专注" },
        startedAtMillis, active.last().end, seconds, active, activeCategory, true)
}

fun AppState.needsAmbient() = timer.isRunning && timer.mode.isWork && settings.ambient != "off"

fun taskCounts(records: List<FocusRecord>) =
    records.filterNot { it.stopwatch }.groupingBy { it.taskId }.eachCount()

// A notification may still be on screen while Room has already advanced a phase.
// Give each running segment its own PendingIntent identity, including after an extension.
internal val TimerSnapshot.notificationKey: String
    get() = "${mode.id}/$startedAtMillis/${if (isStopwatch) runningSince else endTimeMillis}"

internal val TimerSnapshot.extraSeconds: Int
    get() {
        val increment = when (mode) {
            TimerMode.FOCUS -> 300
            TimerMode.SHORT_BREAK, TimerMode.LONG_BREAK -> 60
            TimerMode.STOPWATCH -> return 0
        }
        return if (isRunning && totalSeconds in 1..(10800 - increment)) increment else 0
    }

internal fun TimerSnapshot.extendedAt(now: Long): TimerSnapshot? {
    val extra = extraSeconds
    if (extra == 0 || endTimeMillis <= now) return null
    val delta = extra * 1000L
    // Shift both values so the start of the active span stays unchanged.
    return copy(totalSeconds = totalSeconds + extra, remainingSeconds = remainingSeconds + extra,
        segmentMillis = segmentMillis + delta, endTimeMillis = endTimeMillis + delta)
}
