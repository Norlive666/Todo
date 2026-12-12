package cn.norlive.focus.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Slider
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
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
    onTestVibration: (Boolean) -> Unit,
    onTestSound: (Boolean) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onExportFocusCsv: () -> Unit,
    onImportFocusCsv: () -> Unit,
    onExportBackupJson: () -> Unit,
    onImportBackupJson: () -> Unit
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
            PageHeading("设置", "专注节奏、声音与本地数据")
        }
        item {
            Panel("每日目标与显示") {
                DurationField("每日专注（分钟）", s.goalMinutes, 1, 1440, true) { v ->
                    onUpdateSettings { it.copy(goalMinutes=v) }
                }
                SwitchRow("开始计时后进入沉浸模式", s.autoImmersive) { v -> onUpdateSettings { it.copy(autoImmersive=v) } }
                SwitchRow("沉浸模式下屏幕常亮", s.keepAwake) { v -> onUpdateSettings { it.copy(keepAwake=v) } }
                SwitchRow("操作触感", s.haptics) { v -> onUpdateSettings { it.copy(haptics=v) } }
                SwitchRow("深色模式", s.darkTheme) { v -> onUpdateSettings { it.copy(darkTheme=v) } }
            }
        }
        item {
            Panel("专注环境音") {
                val codes = listOf("off","white","brown","waves")
                Options(listOf("关闭","白噪音","棕噪音","海浪"), codes.indexOf(s.ambient)) { i ->
                    onUpdateSettings { it.copy(ambient=codes[i]) }
                }
                Volume("环境音量",s.ambientVolume) { v -> onUpdateSettings { it.copy(ambientVolume=v) } }
                Text("专注和正计时期间循环播放。暂停或休息时停止。播放期间会显示常驻通知。",
                    style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
            }
        }
        item {
            Panel("结束铃声") {
                val tones = listOf("水晶","和弦","木音","暮色")
                Text("专注结束")
                Options(tones,s.focusTone) { i -> onUpdateSettings { it.copy(focusTone=i) } }
                Text("休息结束")
                Options(tones,s.breakTone) { i -> onUpdateSettings { it.copy(breakTone=i) } }
                Volume("铃声音量",s.cueVolume) { v -> onUpdateSettings { it.copy(cueVolume=v) } }
                Text("在下方提醒设置中开启提示音和试听。",style=MaterialTheme.typography.bodySmall)
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(24.dp),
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
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("震动与提示音提醒", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    SwitchRow("后台计时与常驻倒计时", s.countdownNotification) { v ->
                        onUpdateSettings { it.copy(countdownNotification = v) }
                    }
                    if (!s.countdownNotification && s.ambient == "off") {
                        Text(if (exactAlarmAllowed) "后台仅使用系统闹钟提醒。" else "未开启精确闹钟，息屏后提醒可能延迟。",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    SwitchRow("结束时发送通知", s.finishedNotification) { v ->
                        onUpdateSettings { it.copy(finishedNotification = v) }
                    }

                    HorizontalDivider()
                    Text(
                        "专注结束提醒",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    SwitchRow("专注结束时震动（3 段强震）", s.finishedVibration) { v ->
                        onUpdateSettings { it.copy(finishedVibration = v) }
                    }
                    SwitchRow("专注结束时播放提示音", s.finishedSound) { v ->
                        onUpdateSettings { it.copy(finishedSound = v) }
                    }

                    HorizontalDivider()
                    Text(
                        "休息结束提醒（短休息 / 长休息）",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    SwitchRow("休息结束时震动（2 段轻震）", s.breakFinishedVibration) { v ->
                        onUpdateSettings { it.copy(breakFinishedVibration = v) }
                    }
                    SwitchRow("休息结束时播放提示音", s.breakFinishedSound) { v ->
                        onUpdateSettings { it.copy(breakFinishedSound = v) }
                    }

                    SwitchRow("仅耳机播放铃声与环境音", s.headphonesOnly) { v ->
                        onUpdateSettings { it.copy(headphonesOnly = v) }
                    }
                    Text("使用媒体音量。仅耳机模式下，无法确认耳机输出时静音。蓝牙音箱也可能被识别为耳机；需要绝对安静时请只开震动。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf(true, false).forEach { focus ->
                        val label = if (focus) "专注" else "休息"
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { onTestSound(focus) }, modifier = Modifier.weight(1f)) {
                                Text(label + "试听")
                            }
                            FilledTonalButton(onClick = { onTestVibration(focus) }, modifier = Modifier.weight(1f)) {
                                Text(label + "试震")
                            }
                        }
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
                            enabled = !exactAlarmAllowed,
                            modifier = Modifier.weight(1f)
                        ) { Text(if (exactAlarmAllowed) "精确闹钟：已开启" else "开启精确闹钟") }
                    }
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("数据导入与导出", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "当前共 ${state.tasks.size} 项任务 · ${state.records.size} 条专注记录，导入时会自动去重合并",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onExportFocusCsv,
                            modifier = Modifier.weight(1f),
                            enabled = state.records.isNotEmpty()
                        ) { Text("导出统计 CSV") }
                        OutlinedButton(
                            onClick = onImportFocusCsv,
                            modifier = Modifier.weight(1f)
                        ) { Text("导入统计 CSV") }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onExportBackupJson,
                            modifier = Modifier.weight(1f)
                        ) { Text("导出完整备份") }
                        OutlinedButton(
                            onClick = onImportBackupJson,
                            modifier = Modifier.weight(1f)
                        ) { Text("导入完整备份") }
                    }
                }
            }
        }

        item {
            Text(
                text = "Focus 专注 · 3.3.1",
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
    var text by remember(value, enabled) { mutableStateOf(value.toString()) }
    var editing by remember(value, enabled) { mutableStateOf(false) }
    val manager = LocalFocusManager.current
    fun finish() {
        if (!editing) return
        editing = false
        val next = text.toIntOrNull()?.coerceIn(min, max) ?: value
        text = next.toString()
        if (next != value) onCommit(next)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, modifier = Modifier.weight(1f))
        OutlinedTextField(
            value = text,
            onValueChange = { raw ->
                val digits = raw.filter(Char::isDigit).take(max.toString().length)
                text = digits
            },
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { finish(); manager.clearFocus() }),
            modifier = Modifier.width(92.dp).onFocusChanged { if (it.isFocused) editing = true else finish() }
        )
    }
}

@Composable
private fun Options(labels: List<String>, selected: Int, change: (Int)->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, text ->
            FilterChip(selected=i==selected,onClick={change(i)},label={Text(text)})
        }
    }
}

@Composable
private fun Volume(label: String, volume: Int, save: (Int)->Unit) {
    var current by remember(volume) { mutableStateOf(volume.toFloat()) }
    Text("$label  ${current.toInt()}%",style=MaterialTheme.typography.labelLarge)
    Slider(value=current,onValueChange={current=it},valueRange=0f..100f,onValueChangeFinished={save(current.toInt())})
}
