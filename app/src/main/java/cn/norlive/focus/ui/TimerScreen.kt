package cn.norlive.focus.ui

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.res.painterResource
import cn.norlive.focus.R
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.view.*
import androidx.lifecycle.*
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.norlive.focus.data.*
import cn.norlive.focus.timer.TimerAlertHelper
import java.time.LocalDate
import kotlinx.coroutines.*
import kotlin.math.*

@Composable
private fun display(timer: TimerSnapshot): Int {
    val owner = LocalLifecycleOwner.current
    var value by remember(timer) { mutableIntStateOf(timer.displaySeconds(System.currentTimeMillis())) }
    LaunchedEffect(owner, timer) {
        if (!timer.isRunning) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                val now = System.currentTimeMillis()
                value = timer.displaySeconds(now)
                val remaining = timer.endTimeMillis - now
                if (!timer.isStopwatch && remaining <= 0) break
                delay(if (timer.isStopwatch) 1000L - timer.elapsedMillis(now) % 1000L else (remaining-1)%1000 + 1)
            }
        }
    }
    return value
}

@Composable
private fun Dial(t: TimerSnapshot, accent: Color, goal: Int, round: Int, full: () -> Unit) {
    val seconds = display(t)
    val fraction = if (t.isStopwatch) seconds.toFloat() / (goal * 60)
        else seconds.toFloat()/t.totalSeconds.coerceAtLeast(1)
    val progress = animateFloatAsState(fraction.coerceIn(0f,1f), tween(550), label = "arc")
    val track = colors.surfaceVariant
    BoxWithConstraints(Modifier.widthIn(max=272.dp).fillMaxWidth().aspectRatio(1f)
        .clickable(onClickLabel = "进入沉浸模式", onClick = full), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val w = r * .044f
            val c = center
            val a = progress.value * 360f

            drawCircle(track, r - w/2, style = Stroke(w))
            if (a > 0f) drawArc(accent,-90f,a,false,topLeft = Offset(w/2,w/2),
                size = androidx.compose.ui.geometry.Size(size.width-w,size.height-w),style=Stroke(w,cap=StrokeCap.Round))
            repeat(60) { i ->
                val angle = (i-15)*PI/30
                val d = Offset(cos(angle).toFloat(),sin(angle).toFloat())
                drawLine(accent.copy(alpha=if (i%5==0) .32f else .14f),c+d*(r*.87f),
                    c+d*(r*(if(i%5==0) .807f else .843f)),if (i%5==0) 2.dp.toPx() else 1.dp.toPx())
            }
            val angle = (a - 90)*PI/180
            val tip = c + Offset(cos(angle).toFloat(),sin(angle).toFloat())*(r-w/2)
            drawCircle(Color.White,w*1.23f,tip)
            drawCircle(accent,w*.91f,tip)
        }
        val size = maxWidth.value * (if (seconds >= 36000) .125f else if (seconds >= 3600) .15f else .205f)
        Column(horizontalAlignment=Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.ic_focus_fg),null,Modifier.size(39.dp).graphicsLayer {
                scaleX=2.1f; scaleY=2.1f
            })
            Text(clock(seconds),fontWeight=FontWeight.Normal,maxLines=1,
                style=MaterialTheme.typography.displayMedium.copy(fontFeatureSettings="tnum",letterSpacing=(-1).sp),
                fontSize=(size/LocalDensity.current.fontScale).sp,lineHeight=(size*1.24f/LocalDensity.current.fontScale).sp)
            Text(when {
                t.isRunning -> t.mode.label+"中"
                t.isStarted -> "已暂停"
                t.mode==TimerMode.FOCUS -> "第 ${round+1} 个番茄"
                else -> t.mode.label
            },style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
        }
    }
}

@Composable
fun TimerScreen(state: AppState, date: LocalDate, notifications: Boolean, exact: Boolean, toggle: () -> Unit,
                select: (String?) -> Unit, full: () -> Unit, feedback: () -> Unit,
                submit: ((Context) -> Unit) -> Unit) {
    val context = LocalContext.current
    val t = state.timer
    val s = state.settings
    val accent = colors.primary
    var ambient by remember { mutableStateOf(false) }
    val rounds = remember(state.records,date) {
        val zone=java.time.ZoneId.systemDefault()
        state.records.count { !it.stopwatch && java.time.Instant.ofEpochMilli(it.endMillis-1).atZone(zone).toLocalDate()==date }
    }
    val total = remember(state.records,date) { dailySeconds(state.records,date,date)[date] ?: 0 }
    val selected = state.tasks.find { it.id == state.selectedTaskId }
    var picking by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf(false) }
    var target by remember(t.mode,t.startedAtMillis) { mutableStateOf<TimerMode?>(null) }
    fun change(mode: TimerMode) {
        submit {
            if (FocusStore.state.value.timer == t) FocusStore.switchMode(it,mode)
        }
    }
    target?.let { mode ->
        AlertDialog(onDismissRequest={target=null}, title={Text("放弃本轮进度？")},
            text={Text("已计时的部分不会保存。")},
            confirmButton={ TextButton(onClick={target=null;change(mode)}) {Text(if (mode==t.mode) "重置" else "切换")} },
            dismissButton={ TextButton(onClick={target=null}) {Text("继续本轮")} })
    }
    if (picking) AlertDialog(onDismissRequest={picking=false}, title={Text("选择任务")},
        text={Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState())) {
            TextButton(onClick={select(null);picking=false}) { Text("自由专注") }
            state.tasks.filterNot { it.done }.forEach { task ->
                TextButton(onClick={select(task.id);picking=false}) {Text(task.category+"  ·  "+task.name)}
            }
        }}, confirmButton={TextButton(onClick={picking=false;adding=true}) {Text("新建任务")}},
        dismissButton={TextButton(onClick={picking=false}){Text("关闭")}})
    if (adding) TaskEditor(null, state, { adding=false }, submit)
    if(ambient) AlertDialog(onDismissRequest={ambient=false},title={Text("专注环境音")},
        text={Column {
            AmbientOptions(s) { update -> submit { FocusStore.updateSettings(it,update) } }
        }},confirmButton={TextButton(onClick={ambient=false}) {Text("完成")}})
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val diameter=(maxHeight*.42f).coerceIn(206.dp,272.dp)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min=maxHeight)
            .padding(horizontal=19.dp).padding(bottom=20.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.SpaceBetween) {
            Column {
                PageHeading("专注") { RoundTool(Icons.Rounded.Fullscreen,"沉浸模式",full) }
                Surface(shape=CircleShape,color=colors.surface.copy(alpha=.66f),modifier=Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(4.dp)) {
                        TimerMode.entries.forEach { mode ->
                            val active = t.mode==mode
                            Surface(onClick={
                                if(!active) {feedback();if(t.isStarted)target=mode else change(mode)}
                            },shape=CircleShape,modifier=Modifier.weight(1f),
                                color=if(active) colors.surface else Color.Transparent) {
                                Box(Modifier.heightIn(min=38.dp),contentAlignment=Alignment.Center) {
                                    Text(mode.label,color=if(active)colors.onPrimaryContainer else colors.onSurfaceVariant,
                                        fontWeight=if(active)FontWeight.SemiBold else FontWeight.Normal,fontSize=14.sp)
                                }
                            }
                        }
                    }
                }
            }
            Box(Modifier.padding(vertical=12.dp).widthIn(max=diameter)) {
                Dial(t,accent,s.goalMinutes,rounds,full)
            }
            val pinned=t.isStarted && t.mode.isWork
            Column(horizontalAlignment=Alignment.CenterHorizontally) {
                Row(Modifier.clickable(onClickLabel="选择任务") {picking=true}.padding(10.dp),
                    horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).background(accent,CircleShape))
                    Text(if(pinned) t.activeTaskName.ifBlank{"自由专注"} else selected?.name?:"自由专注",
                        Modifier.weight(1f,fill=false),maxLines=1,overflow=TextOverflow.Ellipsis,
                        fontWeight=FontWeight.Medium,fontSize=17.sp)
                    Icon(Icons.Rounded.ExpandMore,null,modifier=Modifier.size(18.dp))
                }
                if(pinned && t.activeTaskId!=selected?.id)
                    Text("下一轮 · "+(selected?.name?:"自由专注"),maxLines=1,overflow=TextOverflow.Ellipsis,
                        color=colors.onPrimaryContainer,style=MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.widthIn(max=316.dp).fillMaxWidth().padding(vertical=12.dp),
                horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                FilledTonalIconButton(onClick={ambient=true},modifier=Modifier.size(46.dp)) {
                    Icon(Icons.Rounded.Headphones,"环境音",tint=if(s.ambient=="off") colors.onSurfaceVariant else colors.primary)
                }
                Button(onClick=toggle,modifier=Modifier.weight(1f).heightIn(min=52.dp),
                    contentPadding=PaddingValues(horizontal=8.dp,vertical=10.dp)) {
                    Icon(if(t.isRunning) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,null)
                    Spacer(Modifier.width(5.dp))
                    Text(when {t.isRunning->"暂停";t.isStarted->"继续";t.isStopwatch->"开始计时";else->"开始"+t.mode.label})
                }
                FilledTonalIconButton(onClick={target=t.mode},enabled=t.isStarted,modifier=Modifier.size(46.dp)) {
                    Icon(Icons.Rounded.Refresh,"重置")
                }
            }
            if(t.isStopwatch && t.isStarted) OutlinedButton(onClick={
                if(t.displaySeconds(System.currentTimeMillis())<1)
                    android.widget.Toast.makeText(context,"至少计时 1 秒",android.widget.Toast.LENGTH_SHORT).show()
                else submit { FocusStore.finishStopwatch(it) }
            }) { Text("保存正计时") }
            if(!exact && !t.isStopwatch) TextButton(onClick={TimerAlertHelper.openExactAlarmSettings(context)}) {
                Text("锁屏后提醒可能延迟，点此开启精确闹钟")
            }
            if(!notifications && s.countdownNotification) TextButton(onClick={TimerAlertHelper.openNotificationSettings(context)}) {
                Text("开启通知权限以查看后台计时")
            }
            val ratio=total/(60f*s.goalMinutes)
            Column(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=6.dp),
                verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text("今日专注",fontSize=14.sp)
                    Text("${total/60} / ${s.goalMinutes} 分钟",fontSize=14.sp,color=colors.onPrimaryContainer)
                }
                Box(Modifier.fillMaxWidth().height(6.dp).background(colors.surfaceVariant,CircleShape)) {
                    Box(Modifier.fillMaxWidth(ratio.coerceIn(0f,1f)).fillMaxHeight().background(accent,CircleShape))
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text("已完成 $rounds 个番茄",style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                    val cycle=if(t.mode==TimerMode.LONG_BREAK) s.roundsBeforeLongBreak else state.cycleCount%s.roundsBeforeLongBreak
                    Text(if(t.isStopwatch) "${(ratio*100).toInt()}%" else "当前周期  $cycle / ${s.roundsBeforeLongBreak} 轮",
                        style=MaterialTheme.typography.bodySmall,color=colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun DeskClock(state: AppState, toggle: () -> Unit, exit: () -> Unit, save: () -> Unit) {
    val view = LocalView.current
    val window = (LocalContext.current as? ComponentActivity)?.window
    val t = state.timer
    val sec = display(t)
    val ink = lerp(colors.primary,Color.White,.48f)
    DisposableEffect(window,state.settings.keepAwake) {
        val controls = window?.let { WindowCompat.getInsetsController(it,view) }
        val old = view.keepScreenOn
        val behavior = controls?.systemBarsBehavior
        controls?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controls?.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = state.settings.keepAwake
        onDispose {
            view.keepScreenOn = old
            controls?.show(WindowInsetsCompat.Type.systemBars())
            behavior?.let { controls?.systemBarsBehavior = it }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF101619)).padding(18.dp),contentAlignment=Alignment.Center) {
        val size = min(maxHeight.value*.38f, maxWidth.value*(if(sec>=3600) .185f else .278f))/LocalDensity.current.fontScale
        Column(horizontalAlignment=Alignment.CenterHorizontally, modifier=Modifier.verticalScroll(rememberScrollState())) {
            Text(t.mode.label+"   ·   "+(if(t.isStarted)t.activeTaskName.ifBlank{if(t.mode.isWork)"自由专注" else "放松片刻"} else "准备就绪"),
                color=ink,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(clock(sec), fontSize=size.sp, lineHeight=(size*1.25f).sp, maxLines=1,
                color=Color(0xFFFFF5E9),style=MaterialTheme.typography.displayLarge.copy(fontFeatureSettings="tnum"))
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Button(onClick=toggle,colors=ButtonDefaults.buttonColors(containerColor=ink,contentColor=Color.Black)) {
                    Text(if(t.isRunning)"暂停" else if(t.isStarted)"继续" else "开始")
                }
                if(t.isStopwatch&&t.isStarted) TextButton(onClick=save,enabled=sec>0) {Text("保存",color=ink)}
                TextButton(onClick=exit) { Text("退出全屏",color=Color.White) }
            }
        }
    }
}
