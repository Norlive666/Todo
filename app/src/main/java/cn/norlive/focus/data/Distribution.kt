package cn.norlive.focus.data

import kotlin.math.roundToInt

/** Use recorded active time, excluding pauses and time outside the selected period. */
fun distribution(records: List<FocusRecord>, from: Long, until: Long, byTask: Boolean): List<Pair<String,Int>> =
    records.groupBy { if (byTask) it.taskName.ifBlank { "自由专注" } else it.category }
        .map { (name, rows) -> name to rows.sumOf { it.secondsIn(from,until) }.roundToInt() }
        .filter { it.second > 0 }.sortedByDescending { it.second }
