package cn.norlive.focus.data

data class FocusSpan(val start: Long, val end: Long)

fun TimerSnapshot.due(now: Long, expected: Long = -1L): Boolean =
    isRunning && endTimeMillis <= now && (expected <= 0L || endTimeMillis == expected)

fun TimerSnapshot.activeThrough(now: Long): List<FocusSpan> {
    val from = endTimeMillis - segmentMillis
    val until = minOf(now, endTimeMillis)
    return if (isRunning && until > from) spans + FocusSpan(from, until) else spans
}

fun TimerSnapshot.pausedAt(now: Long): TimerSnapshot {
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
    val byName = local.groupBy { it.name }
    val map = mutableMapOf<String, String>()
    val used = incoming.map { it.id }.filter { it in ids }.toMutableSet()
    for (task in incoming) {
        val match = byName[task.name]?.singleOrNull()?.id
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

fun AppState.useForegroundTimer() = timer.isRunning && settings.countdownNotification
