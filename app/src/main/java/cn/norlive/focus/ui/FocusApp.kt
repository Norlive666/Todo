package cn.norlive.focus.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.*
import cn.norlive.focus.ui.theme.HeaderTint
import android.content.res.Configuration
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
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
import cn.norlive.focus.update.AppUpdate
import cn.norlive.focus.update.AppUpdater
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
    onThemeChanged: (Boolean, Int, Int) -> Unit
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
    val appVersion = remember { AppUpdater.installedVersion(context) }
    var availableUpdate by remember { mutableStateOf<AppUpdate?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var autoCheckedUpdate by rememberSaveable { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    val submit: ((Context) -> Unit) -> Unit = { action -> FocusStore.execute(context, command = action) }
    val feedback: () -> Unit = {
        if (settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    LaunchedEffect(openTimerToken) { if (openTimerToken > 0) tab = 0 }
    LaunchedEffect(ready) {
        if (!ready || autoCheckedUpdate) return@LaunchedEffect
        autoCheckedUpdate = true
        try {
            val found = AppUpdater.checkForUpdate(context)
            if (found != null) {
                availableUpdate = found
                showUpdateDialog = true
            }
        } catch (_: Exception) {
            // Silent when auto-checking on launch
        }
    }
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
    FocusTheme(settings) {
        val sky = HeaderTint.current
        val base = colors.background
        val bar = colors.surface
        LaunchedEffect(sky,bar,settings.darkTheme) {
            onThemeChanged(settings.darkTheme, sky.toArgb(), bar.toArgb())
        }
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
        val grouped = tab >= 2
        val backdrop = Brush.verticalGradient(
            0f to sky,
            (if(grouped) .45f else .18f) to lerp(sky,base,.62f),
            (if(grouped) .96f else .34f) to if(grouped) lerp(base,colors.onSurface,.035f) else base
        )
        Scaffold(modifier=Modifier.background(backdrop), containerColor=Color.Transparent,
            contentColor=colors.onSurface, bottomBar = {
            NavigationBar(containerColor = colors.surface, tonalElevation = 0.dp) {
                val icons = listOf(Icons.Outlined.Timer, Icons.Outlined.Checklist, Icons.Outlined.PieChart, Icons.Outlined.Settings)
                listOf("专注", "任务", "统计", "设置").forEachIndexed { i, label ->
                    NavigationBarItem(selected = tab == i, onClick = { feedback(); tab = i },
                        icon = { Icon(icons[i], null) }, label = { Text(label) },
                        colors = NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent,
                            selectedTextColor = colors.onPrimaryContainer,
                            unselectedTextColor = colors.onSurfaceVariant,
                            unselectedIconColor = colors.onSurfaceVariant,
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
                        appVersion = appVersion,
                        checkingUpdate = checkingUpdate,
                        availableUpdateVersion = availableUpdate?.version,
                        onCheckUpdate = {
                            if (!checkingUpdate) {
                                checkingUpdate = true
                                scope.launch {
                                    try {
                                        val found = AppUpdater.checkForUpdate(context)
                                        availableUpdate = found
                                        if (found != null) {
                                            showUpdateDialog = true
                                        } else {
                                            Toast.makeText(context, "当前已是最新版本 (v$appVersion)", Toast.LENGTH_SHORT).show()
                                        }
                                    } catch (e: Exception) {
                                        if (availableUpdate != null) {
                                            showUpdateDialog = true
                                        } else {
                                            val msg = e.message?.takeIf { it.isNotBlank() } ?: "检查更新失败，请检查网络"
                                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        }
                                    } finally {
                                        checkingUpdate = false
                                    }
                                }
                            }
                        },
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
        val activeUpdate = availableUpdate
        if (showUpdateDialog && activeUpdate != null) {
            UpdateDialog(
                update = activeUpdate,
                statusRefreshToken = statusRefreshToken,
                onDismiss = { showUpdateDialog = false }
            )
        }
    }
}
