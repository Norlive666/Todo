package cn.norlive.focus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import cn.norlive.focus.data.AppState
import cn.norlive.focus.data.TimerSettings

@Composable
fun SettingsScreen(
    state: AppState,
    exactAlarmAllowed: Boolean,
    onUpdateSettings: ((TimerSettings) -> TimerSettings) -> Unit,
    onTestVibration: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onExportFocusCsv: () -> Unit,
    onExportGuardCsv: () -> Unit
) {
    val s = state.settings
    val locked = state.timer.isStarted

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Spacer(Modifier.height(8.dp))
            Text("设置", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "自定义番茄节奏、震动提醒与数据导出",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("计时时长", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    if (locked) {
                        Text(
                            "计时进行中，请先重置或完成当前阶段后再修改时长。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    DurationField("专注时长（分钟）", s.focusMinutes, 1, 180, !locked) { v ->
                        onUpdateSettings { it.copy(focusMinutes = v) }
                    }
                    DurationField("短休息（分钟）", s.shortBreakMinutes, 1, 60, !locked) { v ->
                        onUpdateSettings { it.copy(shortBreakMinutes = v) }
                    }
                    DurationField("长休息（分钟）", s.longBreakMinutes, 1, 120, !locked) { v ->
                        onUpdateSettings { it.copy(longBreakMinutes = v) }
                    }
                    DurationField("长休息间隔（轮）", s.roundsBeforeLongBreak, 1, 12, true) { v ->
                        onUpdateSettings { it.copy(roundsBeforeLongBreak = v) }
                    }
                    HorizontalDivider()
                    SwitchRow("自动进入下一阶段", s.autoAdvance) { v ->
                        onUpdateSettings { it.copy(autoAdvance = v) }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("结束震动与提醒", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    SwitchRow("计时中显示常驻通知", s.countdownNotification) { v ->
                        onUpdateSettings { it.copy(countdownNotification = v) }
                    }
                    SwitchRow("结束时发送通知", s.finishedNotification) { v ->
                        onUpdateSettings { it.copy(finishedNotification = v) }
                    }
                    SwitchRow("结束时闹钟级震动（锁屏生效）", s.finishedVibration) { v ->
                        onUpdateSettings { it.copy(finishedVibration = v) }
                    }
                    SwitchRow("结束时播放提示音", s.finishedSound) { v ->
                        onUpdateSettings { it.copy(finishedSound = v) }
                    }

                    FilledTonalButton(
                        onClick = onTestVibration,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Vibration, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("立即测试结束震动")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onOpenNotifications,
                            modifier = Modifier.weight(1f)
                        ) { Text("系统通知设置") }
                        OutlinedButton(
                            onClick = onOpenExactAlarmSettings,
                            modifier = Modifier.weight(1f)
                        ) { Text(if (exactAlarmAllowed) "精确闹钟：已开启" else "开启精确闹钟") }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("外观", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    SwitchRow("深色模式（石墨主题）", s.darkTheme) { v ->
                        onUpdateSettings { it.copy(darkTheme = v) }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("数据导出（CSV）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "当前共 ${state.records.size} 条专注记录 · ${state.distractionLogs.size} 条监督记录",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onExportFocusCsv,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.records.isNotEmpty()
                    ) { Text("导出专注统计 CSV") }
                    OutlinedButton(
                        onClick = onExportGuardCsv,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.distractionLogs.isNotEmpty()
                    ) { Text("导出监督分心 CSV") }
                }
            }
        }

        item {
            Text(
                text = "Focus 专注 · 2.0.2（原生架构重构版）",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DurationField(
    label: String,
    value: Int,
    min: Int,
    max: Int,
    enabled: Boolean,
    onCommit: (Int) -> Unit
) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        OutlinedTextField(
            value = text,
            onValueChange = { raw ->
                val digits = raw.filter(Char::isDigit).take(3)
                text = digits
                val parsed = digits.toIntOrNull()
                if (parsed != null) onCommit(parsed.coerceIn(min, max))
            },
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.width(92.dp)
        )
    }
}
