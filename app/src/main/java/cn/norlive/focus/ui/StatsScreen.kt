package cn.norlive.focus.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.unit.dp
import cn.norlive.focus.data.AppState
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.GuardAction
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun StatsScreen(
    state: AppState,
    appLabelResolver: (String) -> String
) {
    var periodDays by remember { mutableIntStateOf(7) } // 1 = today, 7 = week, 30 = month
    val since = FocusStore.startOfDaysAgo(periodDays - 1)
    val filteredRecords = state.records.filter { it.endMillis >= since }
    val filteredLogs = state.distractionLogs.filter { it.startMillis >= since }
    val totalSeconds = filteredRecords.sumOf { it.durationSeconds }
    val distractionSeconds = filteredLogs.sumOf { it.seconds }

    val dayKeyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA) }
    val dateTimeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.CHINA) }

    val dailyBuckets = remember(filteredRecords, periodDays) {
        val list = mutableListOf<Pair<String, Float>>()
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.DAY_OF_YEAR, -(periodDays - 1))
        repeat(periodDays) {
            val key = dayKeyFmt.format(cal.time)
            val mins = filteredRecords
                .filter { dayKeyFmt.format(Date(it.endMillis)) == key }
                .sumOf { it.durationSeconds } / 60f
            list.add(key to mins)
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        list
    }
    val maxMins = (dailyBuckets.maxOfOrNull { it.second } ?: 1f).coerceAtLeast(1f)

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
                    Text("专注趋势（分钟）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp),
                        horizontalArrangement = Arrangement.spacedBy(if (periodDays > 10) 2.dp else 8.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        dailyBuckets.forEachIndexed { idx, (key, mins) ->
                            val frac = (mins / maxMins).coerceIn(0f, 1f)
                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height((frac * 84f).coerceAtLeast(if (mins > 0f) 4f else 2f).dp)
                                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                        .background(
                                            if (mins > 0f) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        )
                                )
                                if (periodDays <= 7 || idx % 7 == 0) {
                                    Text(
                                        text = key.takeLast(if (periodDays <= 7) 5 else 2),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                StatMetricCard(
                    title = "检测到分心",
                    value = "${filteredLogs.size} 次",
                    modifier = Modifier.weight(1f)
                )
                StatMetricCard(
                    title = "分心停留",
                    value = "$distractionSeconds 秒",
                    modifier = Modifier.weight(1f)
                )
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
            items(filteredRecords.asReversed().take(30)) { rec ->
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

        if (filteredLogs.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text("分心记录", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            items(filteredLogs.asReversed().take(30)) { log ->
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
                            Text(
                                "${appLabelResolver(log.packageName)} · ${log.reason}",
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                "${dateTimeFmt.format(Date(log.startMillis))} · ${GuardAction.fromId(log.actionId).label}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text("${log.seconds} 秒", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
