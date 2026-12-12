package cn.norlive.focus.data

import java.time.*
import kotlin.math.roundToInt

/** Split only days touched by the record. Proportions for old CSV records sum to their actual duration. */
fun dailySeconds(records: List<FocusRecord>, first: LocalDate, last: LocalDate,
                 zone: ZoneId = ZoneId.systemDefault()): Map<LocalDate, Int> {
    val totals = mutableMapOf<LocalDate, Double>()
    val start = first.atStartOfDay(zone).toInstant().toEpochMilli()
    val stop = last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    for (r in records) {
        if (r.endMillis <= start || r.startMillis >= stop) continue
        var day = Instant.ofEpochMilli(maxOf(start,r.startMillis)).atZone(zone).toLocalDate()
        var a = day.atStartOfDay(zone).toInstant().toEpochMilli()
        while (a < minOf(stop,r.endMillis)) {
            val next = day.plusDays(1)
            val b = next.atStartOfDay(zone).toInstant().toEpochMilli()
            val seconds = r.secondsIn(a,b)
            if (seconds > 0) totals[day] = (totals[day] ?: 0.0) + seconds
            a = b
            day = next
        }
    }
    return totals.mapValues { it.value.roundToInt() }
}
