package cn.norlive.focus.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.timer.TimerAlarmReceiver
import cn.norlive.focus.timer.TimerAlertHelper
import cn.norlive.focus.ui.theme.FocusTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FocusApp(
    statusRefreshToken: Int,
    openTimerToken: Int,
    onExportCsv: (filename: String, content: String) -> Unit,
    onImportCsv: () -> Unit,
    onExportBackupJson: (filename: String, content: String) -> Unit,
    onImportBackupJson: () -> Unit,
    onThemeChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by FocusStore.state.collectAsState()
    var currentTab by remember { mutableIntStateOf(0) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showQuickAddTask by remember { mutableStateOf(false) }

    LaunchedEffect(state.settings.darkTheme) {
        onThemeChanged(state.settings.darkTheme)
    }

    LaunchedEffect(openTimerToken) {
        if (openTimerToken > 0) currentTab = 0
    }

    val owner = LocalLifecycleOwner.current
    val deadline = state.timer.endTimeMillis
    LaunchedEffect(owner, deadline, currentTab, statusRefreshToken) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (deadline > 0L) {
                val now = System.currentTimeMillis()
                if (currentTab == 0) nowMillis = now
                val left = deadline - now
                if (left <= 0) {
                    FocusStore.completeTimerIfDue(context, deadline)
                    break
                }
                delay(if (currentTab == 0) (left - 1) % 1000 + 1 else minOf(left, 60_000L))
            }
            if (deadline == 0L) nowMillis = System.currentTimeMillis()
        }
    }

    val notificationsEnabled = remember(statusRefreshToken) {
        TimerAlertHelper.areNotificationsEnabled(context)
    }
    val exactAlarmAllowed = remember(statusRefreshToken) {
        TimerAlarmReceiver.canScheduleExact(context)
    }

    val selectTask: (String?) -> Unit = { id ->
        FocusStore.selectTask(context, id)
        if (state.timer.isStarted && state.timer.mode == cn.norlive.focus.data.TimerMode.FOCUS) {
            Toast.makeText(context, "已更改下一轮任务，本轮记录保持不变", Toast.LENGTH_SHORT).show()
        }
    }
    FocusTheme(darkTheme = state.settings.darkTheme) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    val tabs = listOf(
                        Triple(0, "专注", Icons.Default.Timer),
                        Triple(1, "任务", Icons.Default.Checklist),
                        Triple(2, "统计", Icons.Default.BarChart),
                        Triple(3, "设置", Icons.Default.Settings)
                    )
                    tabs.forEach { (idx, label, icon) ->
                        NavigationBarItem(
                            selected = currentTab == idx,
                            onClick = { currentTab = idx },
                            icon = { Icon(icon, contentDescription = label) },
                            label = { Text(label) }
                        )
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                when (currentTab) {
                    0 -> TimerScreen(
                        state = state,
                        nowMillis = nowMillis,
                        notificationsEnabled = notificationsEnabled,
                        onSwitchMode = { FocusStore.switchMode(context, it) },
                        onToggleStartPause = {
                            if (state.timer.isRunning) FocusStore.pauseTimer(context)
                            else FocusStore.startTimer(context)
                        },
                        onReset = { FocusStore.resetTimer(context) },
                        onOpenNotifications = { TimerAlertHelper.openNotificationSettings(context) },
                        onSelectTask = selectTask,
                        onToggleTaskDone = { id, done -> FocusStore.toggleTaskDone(context, id, done) },
                        onAddTask = { showQuickAddTask = true }
                    )

                    1 -> TasksScreen(
                        state = state,
                        onSelectTask = selectTask,
                        onToggleDone = { id, done -> FocusStore.toggleTaskDone(context, id, done) },
                        onSaveTask = { id, name, est ->
                            FocusStore.upsertTask(context, id, name, est)
                        },
                        onDeleteTask = { FocusStore.deleteTask(context, it) }
                    )

                    2 -> StatsScreen(state = state)

                    3 -> SettingsScreen(
                        state = state,
                        exactAlarmAllowed = exactAlarmAllowed,
                        onUpdateSettings = { FocusStore.updateSettings(context, it) },
                        onTestVibration = { focus ->
                            val ok = TimerAlertHelper.testVibration(context, forFocus = focus)
                            Toast.makeText(
                                context,
                                if (ok) "已触发结束震动波形" else "当前设备不支持震动或系统已禁用震动",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onTestSound = { focus ->
                            val ok = TimerAlertHelper.testSound(context, focus, state.settings.headphonesOnly)
                            Toast.makeText(
                                context,
                                if (ok) "正在试听，请检查媒体音量和输出设备" else "未播放，请检查耳机连接和媒体音量",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onOpenNotifications = { TimerAlertHelper.openNotificationSettings(context) },
                        onOpenExactAlarmSettings = { TimerAlertHelper.openExactAlarmSettings(context) },
                        onExportFocusCsv = {
                            val today = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
                            scope.launch {
                                val content = withContext(Dispatchers.Default) { FocusStore.buildFocusCsv(state.records) }
                                onExportCsv("Focus-统计-$today.csv", content)
                            }
                        },
                        onImportFocusCsv = onImportCsv,
                        onExportBackupJson = {
                            val today = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
                            scope.launch {
                                val content = withContext(Dispatchers.Default) { FocusStore.exportBackupJson() }
                                onExportBackupJson("Focus-备份-$today.json", content)
                            }
                        },
                        onImportBackupJson = onImportBackupJson
                    )
                }
            }
        }

        if (showQuickAddTask) {
            TaskEditorDialog(
                initial = null,
                onDismiss = { showQuickAddTask = false },
                onSave = { name, est ->
                    FocusStore.upsertTask(context, null, name, est)
                    showQuickAddTask = false
                },
                onDelete = null
            )
        }
    }
}
