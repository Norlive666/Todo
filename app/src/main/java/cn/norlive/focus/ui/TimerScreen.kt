package cn.norlive.focus.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.norlive.focus.data.AppState
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.FocusTask
import cn.norlive.focus.data.TimerMode
import cn.norlive.focus.timer.FocusSessionService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TimerScreen(
    state: AppState,
    nowMillis: Long,
    notificationsEnabled: Boolean,
    onSwitchMode: (TimerMode) -> Unit,
    onToggleStartPause: () -> Unit,
    onReset: () -> Unit,
    onOpenNotifications: () -> Unit,
    onSelectTask: (String?) -> Unit,
    onToggleTaskDone: (String, Boolean) -> Unit,
    onAddTask: () -> Unit
) {
    val timer = state.timer
    val remaining = timer.liveRemainingSeconds(nowMillis)
    val total = timer.totalSeconds.coerceAtLeast(1)
    val progress = (1f - remaining.toFloat() / total.toFloat()).coerceIn(0f, 1f)
    val pendingTasks = remember(state.tasks) { state.tasks.filter { !it.done } }
    val counts = remember(state.records) { state.records.groupingBy { it.taskId }.eachCount() }
    var pendingChange by remember(timer.mode, timer.startedAtMillis) { mutableStateOf<TimerMode?>(null) }
    pendingChange?.let { target ->
        val reset = target == timer.mode
        AlertDialog(
            onDismissRequest = { pendingChange = null },
            title = { Text(if (reset) "重置本轮？" else "切换到" + target.label + "？") },
            text = { Text("当前进度将清空，本轮不会计入统计。") },
            dismissButton = { TextButton(onClick = { pendingChange = null }) { Text("保留进度") } },
            confirmButton = {
                TextButton(onClick = {
                    pendingChange = null
                    if (FocusStore.state.value.timer == timer) {
                        if (reset) onReset() else onSwitchMode(target)
                    }
                }) { Text(if (reset) "重置" else "切换") }
            }
        )
    }
    val todayStart = FocusStore.startOfDaysAgo(0)
    val completedToday = remember(state.records, todayStart) { state.records.count { it.endMillis >= todayStart } }
    val currentTaskName = if (timer.mode != TimerMode.FOCUS) timer.mode.label else if (timer.isStarted) {
        timer.activeTaskName.ifBlank { "自由专注" }
    } else {
        state.tasks.firstOrNull { it.id == state.selectedTaskId && !it.done }?.name ?: "自由专注"
    }
    val dateHeader = remember(todayStart) { SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(todayStart)) }
    val rounds = state.settings.roundsBeforeLongBreak.coerceAtLeast(1)
    val currentRound = (state.cycleCount - if (timer.mode == TimerMode.FOCUS) 0 else 1).coerceAtLeast(0) % rounds + 1

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "今日专注",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "$dateHeader · 今日已完成 $completedToday 个番茄",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "$currentRound / $rounds 轮",
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                    ) {
                        TimerMode.entries.forEach { mode ->
                            FilterChip(
                                selected = timer.mode == mode,
                                onClick = { if (timer.mode != mode) { if (timer.isStarted) pendingChange = mode else onSwitchMode(mode) } },
                                label = { Text(mode.label) }
                            )
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    val ringTrack = MaterialTheme.colorScheme.surfaceVariant
                    val ringActive by animateColorAsState(when (timer.mode) {
                        TimerMode.FOCUS -> MaterialTheme.colorScheme.primary
                        TimerMode.SHORT_BREAK -> if (state.settings.darkTheme) Color(0xFF75DCC0) else Color(0xFF19775E)
                        TimerMode.LONG_BREAK -> if (state.settings.darkTheme) Color(0xFF9EBBFF) else Color(0xFF4266AA)
                    }, label = "modeColor")
                    Box(
                        modifier = Modifier.widthIn(max = 278.dp).fillMaxWidth().aspectRatio(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeWidth = 12.dp.toPx()
                            val inset = strokeWidth / 2f
                            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                            drawArc(
                                color = ringTrack,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                            drawArc(
                                color = ringActive,
                                startAngle = -90f,
                                sweepAngle = 360f * progress,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = FocusSessionService.formatClock(remaining),
                                fontSize = if (remaining >= 6000) 40.sp else 48.sp,
                                maxLines = 1,
                                style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = currentTaskName,
                                modifier = Modifier.fillMaxWidth(.72f),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onToggleStartPause,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(28.dp)
                        ) {
                            Icon(
                                imageVector = if (timer.isRunning) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = when {
                                    timer.isRunning -> "暂停"
                                    timer.isStarted -> "继续"
                                    else -> "开始" + timer.mode.label
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        OutlinedButton(
                            onClick = { if (timer.isStarted) pendingChange = timer.mode else onReset() },
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(28.dp)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("重置")
                        }
                    }

                    if (timer.isRunning && state.settings.countdownNotification && !notificationsEnabled) {
                        Spacer(Modifier.height(12.dp))
                        FilledTonalButton(
                            onClick = onOpenNotifications,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("开启通知权限以显示倒计时状态")
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "待办任务",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                FilledTonalButton(onClick = onAddTask) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("新建")
                }
            }
        }

        if (pendingTasks.isEmpty()) {
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Text(
                        text = "暂无待办任务，可以直接自由专注或新建学习计划",
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(pendingTasks, key = { it.id }) { task ->
                val doneCount = counts[task.id] ?: 0
                val selected = state.selectedTaskId == task.id
                TaskRowCard(
                    task = task,
                    completedPomodoros = doneCount,
                    selected = selected,
                    onClick = { onSelectTask(if (selected) null else task.id) },
                    onToggleDone = { onToggleTaskDone(task.id, it) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
internal fun TaskRowCard(
    task: FocusTask,
    completedPomodoros: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onToggleDone: (Boolean) -> Unit,
    trailing: (@Composable () -> Unit)? = null
) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = task.done, onCheckedChange = onToggleDone)
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = task.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                )
                Text(
                    text = "$completedPomodoros / ${task.estimatedPomodoros} 个番茄" +
                        if (selected) " · 已选" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            trailing?.invoke()
        }
    }
}
