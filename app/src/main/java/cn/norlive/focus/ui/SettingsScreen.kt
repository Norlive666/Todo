package cn.norlive.focus.ui

import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import cn.norlive.focus.timer.LiveTimer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import cn.norlive.focus.data.*
import cn.norlive.focus.ui.theme.pigment

private enum class Section(val title: String, val icon: ImageVector) {
    THEME("主题颜色", Icons.Outlined.Palette),
    DISPLAY("显示与交互", Icons.Outlined.Tune),
    TIMER("计时与休息", Icons.Outlined.Timer),
    GOAL("每日目标", Icons.Outlined.Flag),
    AMBIENT("专注环境音", Icons.Outlined.Headphones),
    ALERTS("铃声与震动", Icons.Outlined.VolumeUp),
    NOTICE("通知与后台计时", Icons.Outlined.Notifications),
    DATA("数据导入与导出", Icons.Outlined.FolderOpen),
    UPDATE("检查更新", Icons.Outlined.SystemUpdate)
}
private val soundCodes = listOf("off","white","brown","waves")
private val soundNames = listOf("关闭","白噪音","棕噪音","海浪")

@Composable
private fun Directory(
    state: AppState,
    exact: Boolean,
    appVersion: String,
    checkingUpdate: Boolean,
    availableUpdateVersion: String?,
    open: (Section) -> Unit
) {
    val s=state.settings
    val values = mapOf(
        Section.THEME to themeName(s.themeHex),
        Section.DISPLAY to if (s.darkTheme) "深色" else "浅色",
        Section.TIMER to "${s.focusMinutes} / ${s.shortBreakMinutes} / ${s.longBreakMinutes} 分钟",
        Section.GOAL to "${s.goalMinutes} 分钟",
        Section.AMBIENT to soundNames[soundCodes.indexOf(s.ambient).coerceAtLeast(0)],
        Section.ALERTS to when {
            s.finishedSound || s.breakFinishedSound -> "已开铃声"
            s.finishedVibration || s.breakFinishedVibration -> "仅震动"
            else -> "静音"
        },
        Section.NOTICE to if (!exact) "检查权限" else if(s.countdownNotification) "常驻计时" else "系统闹钟",
        Section.DATA to "${state.records.size} 条记录",
        Section.UPDATE to when {
            checkingUpdate -> "检查中..."
            availableUpdateVersion != null -> "新版本 v$availableUpdateVersion"
            else -> "v$appVersion"
        }
    )
    val groups = listOf(listOf(Section.THEME,Section.DISPLAY),
        listOf(Section.TIMER,Section.GOAL,Section.AMBIENT,Section.ALERTS,Section.NOTICE),
        listOf(Section.DATA,Section.UPDATE))
    groups.forEach { group ->
        Surface(shape=RoundedCornerShape(20.dp),color=colors.surface) {
            Column {
                group.forEachIndexed { index, page ->
                    if(index>0) HorizontalDivider(Modifier.padding(start=52.dp,end=16.dp))
                    Row(Modifier.fillMaxWidth().clickable { open(page) }.heightIn(min=59.dp)
                        .padding(horizontal=15.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        Icon(page.icon,null,tint=colors.onPrimaryContainer,modifier=Modifier.size(22.dp))
                        Text(page.title,Modifier.weight(1f),fontSize=15.sp)
                        if(page==Section.THEME) Box(Modifier.size(14.dp).background(pigment(s.themeHex),CircleShape))
                        val highlightUpdate = page == Section.UPDATE && availableUpdateVersion != null && !checkingUpdate
                        Text(values.getValue(page),Modifier.widthIn(max=124.dp),style=MaterialTheme.typography.bodySmall,
                            color=if (highlightUpdate) colors.primary else colors.onSurfaceVariant,
                            fontWeight=if (highlightUpdate) FontWeight.Medium else FontWeight.Normal,
                            maxLines=1,overflow=TextOverflow.Ellipsis)
                        if (page == Section.UPDATE && checkingUpdate) {
                            CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Outlined.ChevronRight,null,tint=colors.onSurfaceVariant,modifier=Modifier.size(17.dp))
                        }
                    }
                }
            }
        }
    }
    Text("Focus  ·  v$appVersion",color=colors.onSurfaceVariant,style=MaterialTheme.typography.bodySmall,
        modifier=Modifier.padding(8.dp))
}

@Composable
fun SettingsScreen(
    state: AppState,
    exactAlarmAllowed: Boolean,
    onUpdateSettings: ((TimerSettings) -> TimerSettings) -> Unit,
    appVersion: String,
    checkingUpdate: Boolean,
    availableUpdateVersion: String?,
    onCheckUpdate: () -> Unit,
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
    var page by rememberSaveable { mutableStateOf<Section?>(null) }
    var palette by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun back() {
        focus.clearFocus()
        page=null
    }
    BackHandler(enabled=page!=null) { back() }
    if(palette) PaletteDialog(s,onUpdateSettings) { palette=false }
    AnimatedContent(targetState=page, modifier=Modifier.fillMaxSize(),
        transitionSpec={
            val direction = if(targetState==null) -1 else 1
            (fadeIn()+slideInHorizontally { direction*it/6 }) togetherWith fadeOut()
        },label="settings") { target ->
        Column(Modifier.fillMaxSize().padding(horizontal=16.dp).imePadding()) {
            if (target==null) PageHeading("设置")
            else Row(Modifier.fillMaxWidth().heightIn(min=70.dp),verticalAlignment=Alignment.CenterVertically) {
                RoundTool(Icons.Outlined.ArrowBack,"返回设置",::back)
                Spacer(Modifier.width(10.dp))
                Text(target.title,fontSize=21.sp,fontWeight=FontWeight.SemiBold)
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom=20.dp),
                verticalArrangement=Arrangement.spacedBy(12.dp)) {
                when(target) {
                    null, Section.THEME, Section.UPDATE -> Directory(
                        state = state,
                        exact = exactAlarmAllowed,
                        appVersion = appVersion,
                        checkingUpdate = checkingUpdate,
                        availableUpdateVersion = availableUpdateVersion
                    ) {
                        when (it) {
                            Section.THEME -> palette = true
                            Section.UPDATE -> onCheckUpdate()
                            else -> page = it
                        }
                    }
                    Section.DISPLAY -> Panel {
                        SwitchRow("深色模式",s.darkTheme) { v -> onUpdateSettings { it.copy(darkTheme=v) } }
                        SwitchRow("开始计时后进入沉浸模式",s.autoImmersive) { v -> onUpdateSettings { it.copy(autoImmersive=v) } }
                        SwitchRow("沉浸模式下屏幕常亮",s.keepAwake) { v -> onUpdateSettings { it.copy(keepAwake=v) } }
                        SwitchRow("操作触感",s.haptics) { v -> onUpdateSettings { it.copy(haptics=v) } }
                    }
                    Section.GOAL -> Panel {
                        DurationField("每日专注（分钟）",s.goalMinutes,1,1440,true) { v ->
                            onUpdateSettings { it.copy(goalMinutes=v) }
                        }
                        Hint("专注页的进度条和统计热力图会使用这个目标。")
                    }
                    Section.TIMER -> Panel {
                        if(locked) Hint("完成或重置当前计时后，可以调整时长。")
                        DurationField("专注（分钟）",s.focusMinutes,1,180,!locked) { v -> onUpdateSettings { it.copy(focusMinutes=v) } }
                        DurationField("短休息（分钟）",s.shortBreakMinutes,1,60,!locked) { v -> onUpdateSettings { it.copy(shortBreakMinutes=v) } }
                        DurationField("长休息（分钟）",s.longBreakMinutes,1,120,!locked) { v -> onUpdateSettings { it.copy(longBreakMinutes=v) } }
                        DurationField("长休息间隔（轮）",s.roundsBeforeLongBreak,1,12,true) { v -> onUpdateSettings { it.copy(roundsBeforeLongBreak=v) } }
                        SwitchRow("自动进入下一阶段",s.autoAdvance) { v -> onUpdateSettings { it.copy(autoAdvance=v) } }
                    }
                    Section.AMBIENT -> Panel {
                        AmbientOptions(s,onUpdateSettings)
                        Hint("专注和正计时期间循环播放。暂停或休息时停止。播放期间保留常驻通知。")
                        HeadphoneSetting(s,onUpdateSettings)
                    }
                    Section.ALERTS -> {
                        listOf(true,false).forEach { work ->
                            Panel(if(work) "专注结束" else "休息结束") {
                                SwitchRow("播放提示音",if(work) s.finishedSound else s.breakFinishedSound) { v ->
                                    onUpdateSettings { if(work) it.copy(finishedSound=v) else it.copy(breakFinishedSound=v) }
                                }
                                Options(listOf("水晶","和弦","木音","暮色"),if(work) s.focusTone else s.breakTone) { i ->
                                    onUpdateSettings { if(work) it.copy(focusTone=i) else it.copy(breakTone=i) }
                                }
                                SwitchRow(if(work) "三段强震" else "两段轻震",if(work) s.finishedVibration else s.breakFinishedVibration) { v ->
                                    onUpdateSettings { if(work) it.copy(finishedVibration=v) else it.copy(breakFinishedVibration=v) }
                                }
                                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                    FilledTonalButton({onTestSound(work)},Modifier.weight(1f)) { Text("试听") }
                                    FilledTonalButton({onTestVibration(work)},Modifier.weight(1f)) { Text("试震") }
                                }
                            }
                        }
                        Panel {
                            Volume("铃声音量",s.cueVolume) { v -> onUpdateSettings { it.copy(cueVolume=v) } }
                            HeadphoneSetting(s,onUpdateSettings)
                        }
                    }
                    Section.NOTICE -> Panel {
                        SwitchRow("常驻倒计时通知",s.countdownNotification) { v -> onUpdateSettings { it.copy(countdownNotification=v) } }
                        SwitchRow("结束时发送通知",s.finishedNotification) { v -> onUpdateSettings { it.copy(finishedNotification=v) } }
                        Hint(when {
                            !exactAlarmAllowed -> "未开启精确闹钟，熄屏后提醒可能延迟。"
                            s.ambient!="off" -> "播放环境音时需要保留常驻通知。"
                            !s.countdownNotification -> "后台仅使用系统闹钟提醒。"
                            else -> "精确闹钟已开启。熄屏时通知显示预计结束时间。"
                        })
                        if (LiveTimer.available) {
                            HorizontalDivider()
                            SwitchRow("超级岛与实时通知",s.liveTimer) { v -> onUpdateSettings { it.copy(liveTimer=v) } }
                            if (s.liveTimer) {
                                if (!s.countdownNotification) Hint("请先开启常驻倒计时通知。")
                                else IslandStatus(state.timer.isRunning)
                            }
                        }
                        FilledTonalButton(onClick=onOpenNotifications,modifier=Modifier.fillMaxWidth()) { Text("系统通知设置") }
                        if (!exactAlarmAllowed) OutlinedButton(onClick=onOpenExactAlarmSettings,
                            modifier=Modifier.fillMaxWidth()) { Text("开启精确闹钟") }
                    }
                    Section.DATA -> {
                        Panel("完整备份 · JSON") {
                            Hint("${state.tasks.size} 项任务 · ${state.records.size} 条专注记录。导入会合并去重，并采用备份中的设置。")
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onExportBackupJson,Modifier.weight(1f)) { Text("导出备份") }
                                OutlinedButton(onImportBackupJson,Modifier.weight(1f)) { Text("导入备份") }
                            }
                        }
                        Panel("专注统计 · CSV") {
                            Hint("仅包含统计记录。需要换机或恢复设置时请使用完整备份。")
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(onExportFocusCsv,Modifier.weight(1f),enabled=state.records.isNotEmpty()) { Text("导出统计") }
                                OutlinedButton(onImportFocusCsv,Modifier.weight(1f)) { Text("导入统计") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text,style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
}

@Composable
private fun HeadphoneSetting(s: TimerSettings, save: ((TimerSettings)->TimerSettings)->Unit) {
    SwitchRow("仅耳机播放铃声与环境音",s.headphonesOnly) { v -> save { it.copy(headphonesOnly=v) } }
    Hint("使用媒体音量。仅耳机模式下，无法确认耳机输出时静音。蓝牙音箱也可能被识别为耳机。")
}

@Composable
fun AmbientOptions(s: TimerSettings, save: ((TimerSettings)->TimerSettings)->Unit) {
    Options(soundNames,soundCodes.indexOf(s.ambient)) { i -> save { it.copy(ambient=soundCodes[i]) } }
    Volume("环境音量",s.ambientVolume) { v -> save { it.copy(ambientVolume=v) } }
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

@Composable
private fun IslandStatus(running: Boolean) {
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    var refresh by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("正在检测通知权限…") }
    LaunchedEffect(owner,refresh,running) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            status = withContext(Dispatchers.IO) {
                runCatching { LiveTimer.report(context.applicationContext) }
                    .getOrDefault("无法读取系统状态，请检查系统通知设置。")
            }
        }
    }
    Hint(status)
    Hint("最终显示由系统决定。若未上岛，仍保留普通计时通知。")
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick={ refresh++ }, modifier=Modifier.weight(1f)) { Text("重新检测") }
        if(LiveTimer.androidLive) OutlinedButton(onClick={ LiveTimer.openPromotion(context) },
            modifier=Modifier.weight(1f)) { Text("实时通知设置") }
    }
}
