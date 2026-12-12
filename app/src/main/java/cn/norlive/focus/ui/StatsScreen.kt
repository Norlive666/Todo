package cn.norlive.focus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.norlive.focus.data.AppState
import cn.norlive.focus.data.FocusStore
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private data class ChartBar(
    val label: String,
    val minutes: Float
)

@Composable
fun StatsScreen(state: AppState) {
    var periodDays by remember { mutableIntStateOf(7) } // 1 = today (hourly), 7 = week, 30 = month
    val since = FocusStore.startOfDaysAgo(periodDays - 1)
    val filteredRecords = state.records.filter { it.endMillis >= since }
    val totalSeconds = filteredRecords.sumOf { it.durationSeconds }

    val dayKeyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA) }
    val shortDateFmt = remember { SimpleDateFormat("MM-dd", Locale.CHINA) }
    val dateTimeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA) }

    val bars = remember(filteredRecords, periodDays) {
        if (periodDays == 1) {
            // Today: 12 two-hour slots (00-02 .. 22-24) for a clean, readable hourly distribution.
            val buckets = FloatArray(12)
            val cal = Calendar.getInstance()
            for (r in filteredRecords) {
                cal.timeInMillis = r.endMillis
                val slot = (cal.get(Calendar.HOUR_OF_DAY) / 2).coerceIn(0, 11)
                buckets[slot] += r.durationSeconds / 60f
            }
            (0 until 12).map { slot ->
                ChartBar(
                    label = String.format(Locale.US, "%02d:00", slot * 2),
                    minutes = buckets[slot]
                )
            }
        } else {
            val list = mutableListOf<ChartBar>()
            val cal = Calendar.getInstance()
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            cal.add(Calendar.DAY_OF_YEAR, -(periodDays - 1))
            repeat(periodDays) {
                val key = dayKeyFmt.format(cal.time)
                val shortLabel = shortDateFmt.format(cal.time)
                val mins = filteredRecords
                    .filter { dayKeyFmt.format(Date(it.endMillis)) == key }
                    .sumOf { it.durationSeconds } / 60f
                list.add(ChartBar(label = shortLabel, minutes = mins))
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
            list
        }
    }

    val rawMax = bars.maxOfOrNull { it.minutes } ?: 0f
    val maxScale = rawMax.coerceAtLeast(1f)
    val chartTitle = when (periodDays) {
        1 -> "今日时段分布（分钟）"
        7 -> "近 7 天专注趋势（分钟）"
        else -> "近 30 天专注趋势（分钟）"
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text("专注统计", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1 to "今日", 7 to "近 7 天", 30 to "近 30 天").forEach { (days, label) ->
                    FilterChip(
                        selected = periodDays == days,
                        onClick = { periodDays = days },
                        label = { Text(label) }
                    )
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatMetricCard(
                    title = "专注次数",
                    value = "${filteredRecords.size} 次",
                    modifier = Modifier.weight(1f)
                )
                StatMetricCard(
                    title = "专注时长",
                    value = formatDurationLabel(totalSeconds),
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(chartTitle, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        if (rawMax > 0f) {
                            Text(
                                text = "峰值 ${rawMax.roundToInt()} 分钟",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    val barMaxWidth = when (periodDays) {
                        1 -> 16.dp
                        7 -> 24.dp
                        else -> 7.dp
                    }
                    val barGap = when (periodDays) {
                        1 -> 6.dp
                        7 -> 8.dp
                        else -> 3.dp
                    }
                    val showBarValues = periodDays <= 7

                    // Dedicated bar canvas — all bars sit on the exact same bottom baseline.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(124.dp)
                    ) {
                        // Subtle top & middle reference lines
                        HorizontalDivider(
                            modifier = Modifier.align(Alignment.TopCenter),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        )
                        HorizontalDivider(
                            modifier = Modifier.align(Alignment.Center),
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(barGap),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            bars.forEach { bar ->
                                val frac = if (rawMax > 0f) (bar.minutes / maxScale).coerceIn(0f, 1f) else 0f
                                val maxBarHeightDp = if (showBarValues) 94f else 112f
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Bottom
                                ) {
                                    if (showBarValues && bar.minutes > 0f) {
                                        Text(
                                            text = "${bar.minutes.roundToInt()}",
                                            fontSize = 10.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                        Spacer(Modifier.height(2.dp))
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .widthIn(max = barMaxWidth)
                                            .height(
                                                if (bar.minutes > 0f) {
                                                    (frac * maxBarHeightDp).coerceAtLeast(6f).dp
                                                } else {
                                                    3.dp
                                                }
                                            )
                                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                            .background(
                                                if (bar.minutes > 0f) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surfaceVariant
                                            )
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    Spacer(Modifier.height(6.dp))

                    // Dedicated X-axis label row — never squeezes labels inside narrow bars or shifts bar heights!
                    when (periodDays) {
                        1 -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                listOf("00:00", "06:00", "12:00", "18:00", "24:00").forEach { tick ->
                                    Text(
                                        text = tick,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        7 -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(barGap)
                            ) {
                                bars.forEach { bar ->
                                    Text(
                                        text = bar.label,
                                        modifier = Modifier.weight(1f),
                                        textAlign = TextAlign.Center,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }

                        else -> {
                            val tickIndices = listOf(0, 7, 14, 21, bars.lastIndex).distinct()
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                tickIndices.forEach { idx ->
                                    Text(
                                        text = bars[idx].label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Text("专注记录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }

        if (filteredRecords.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Text(
                        "完成一次专注后，这里将显示真实记录",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(filteredRecords.asReversed().take(50)) { rec ->
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rec.taskName, fontWeight = FontWeight.Medium)
                            Text(
                                dateTimeFmt.format(Date(rec.endMillis)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            "${(rec.durationSeconds + 30) / 60} 分钟",
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun StatMetricCard(title: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun formatDurationLabel(seconds: Int): String {
    val mins = seconds / 60
    return if (mins >= 60) "${mins / 60}小时 ${mins % 60}分" else "$mins 分钟"
}
