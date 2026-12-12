package cn.norlive.focus.ui

import android.content.Context
import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cn.norlive.focus.data.*
import cn.norlive.focus.timer.TimerAlarmReceiver
import cn.norlive.focus.timer.TimerAlertHelper
import cn.norlive.focus.ui.theme.FocusTheme
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.*

@Composable
fun FocusApp(
    statusRefreshToken: Int,
    openTimerToken: Int,
    onExportCsv: (String, String) -> Unit,
    onImportCsv: () -> Unit,
    onExportBackupJson: (String, String) -> Unit,
    onImportBackupJson: () -> Unit,
    onThemeChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val state by FocusStore.state.collectAsStateWithLifecycle()
    val ready by FocusStore.ready.collectAsStateWithLifecycle()
    val error by FocusStore.error.collectAsStateWithLifecycle()
    val timer = state.timer
    val settings = state.settings
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var full by rememberSaveable { mutableStateOf(false) }
    val wide = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var date by remember { mutableStateOf(LocalDate.now()) }
    val owner = LocalLifecycleOwner.current
    val submit: ((Context) -> Unit) -> Unit = { action -> FocusStore.execute(context, command = action) }
    val feedback: () -> Unit = {
        if (settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }
    LaunchedEffect(settings.darkTheme) { onThemeChanged(settings.darkTheme) }
    LaunchedEffect(openTimerToken) { if (openTimerToken > 0) tab = 0 }
    LaunchedEffect(wide, tab) { if (tab == 0) full = wide || (timer.isRunning && settings.autoImmersive) }
    LaunchedEffect(timer.isStarted, timer.mode) {
        if (timer.isStarted && settings.autoImmersive && tab == 0) full = true
        if (!timer.isStarted && !wide) full = false
    }
    LaunchedEffect(owner, statusRefreshToken) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                date = LocalDate.now()
                val tomorrow = date.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
                delay((tomorrow - System.currentTimeMillis()).coerceAtLeast(1000L))
            }
        }
    }
    // A single foreground deadline, independent of the visible page or notification option.
    LaunchedEffect(owner, timer.endTimeMillis) {
        if (timer.endTimeMillis <= 0L || timer.isStopwatch) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val expected = timer.endTimeMillis
            while (System.currentTimeMillis() < expected)
                delay((expected - System.currentTimeMillis()).coerceIn(1L, 60_000L))
            submit { FocusStore.completeTimerIfDue(it, expected) }
        }
    }
    BackHandler(enabled = full || tab != 0) { if (full) full = false else tab = 0 }
    FocusTheme(settings.darkTheme) {
        if (!ready) {
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (error) Button(onClick = { submit {} }) { Text("读取失败，重试") }
                    else CircularProgressIndicator()
                }
            }
            return@FocusTheme
        }
        val notifications = remember(statusRefreshToken) { TimerAlertHelper.areNotificationsEnabled(context) }
        val exact = remember(statusRefreshToken) { TimerAlarmReceiver.canScheduleExact(context) }
        val set: ((TimerSettings) -> TimerSettings) -> Unit = { change ->
            submit { FocusStore.updateSettings(it, change) }
        }
        val select: (String?) -> Unit = { id ->
            feedback()
            submit { FocusStore.selectTask(it, id) }
            if (timer.mode.isWork && timer.isStarted)
                Toast.makeText(context,"已选择下一轮任务，本轮归属不变",Toast.LENGTH_SHORT).show()
        }
        val toggle: () -> Unit = {
            feedback()
            submit {
                if (FocusStore.state.value.timer == timer) {
                    if (timer.isRunning) FocusStore.pauseTimer(it) else FocusStore.startTimer(it)
                }
            }
        }
        if (full && tab == 0) {
            DeskClock(state, toggle, { full = false }, {
                submit { FocusStore.finishStopwatch(it) }
            })
            return@FocusTheme
        }
        Scaffold(containerColor = colors.background, bottomBar = {
            NavigationBar(containerColor = colors.surface, tonalElevation = 0.dp) {
                val icons = listOf(Icons.Rounded.Timer, Icons.Rounded.Checklist, Icons.Rounded.BarChart, Icons.Rounded.Settings)
                listOf("专注", "任务", "统计", "设置").forEachIndexed { i, label ->
                    NavigationBarItem(selected = tab == i, onClick = { feedback(); tab = i },
                        icon = { Icon(icons[i], null) }, label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = colors.primaryContainer,
                            selectedIconColor = colors.onPrimaryContainer))
                }
            }
        }) { inset ->
            AnimatedContent(tab, modifier = Modifier.fillMaxSize().padding(inset),
                transitionSpec = { (fadeIn(tween(180)) + slideInVertically { it/30 }) togetherWith fadeOut(tween(110)) },
                label = "page") { page ->
                when (page) {
                    0 -> TimerScreen(state, date, notifications, exact, toggle, select, { full = true }, feedback, submit)
                    1 -> TasksScreen(state, select, feedback, submit) { tab = 0 }
                    2 -> StatsScreen(state, date)
                    else -> SettingsScreen(state, exact, set,
                        onTestVibration = { TimerAlertHelper.testVibration(context, it) },
                        onTestSound = {
                            if (!TimerAlertHelper.testSound(context, it, settings))
                                Toast.makeText(context, "请检查媒体音量和耳机连接", Toast.LENGTH_SHORT).show()
                        },
                        onOpenNotifications = { TimerAlertHelper.openNotificationSettings(context) },
                        onOpenExactAlarmSettings = { TimerAlertHelper.openExactAlarmSettings(context) },
                        onExportFocusCsv = {
                            scope.launch {
                                val text = withContext(Dispatchers.Default) { FocusStore.buildFocusCsv(state.records) }
                                onExportCsv("Focus-统计-$date.csv", text)
                            }
                        },
                        onImportFocusCsv = onImportCsv,
                        onExportBackupJson = {
                            scope.launch {
                                val text = withContext(Dispatchers.Default) { FocusStore.exportBackupJson() }
                                onExportBackupJson("Focus-备份-$date.json", text)
                            }
                        },
                        onImportBackupJson = onImportBackupJson)
                }
            }
        }
    }
}
