package cn.norlive.focus.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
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
import cn.norlive.focus.data.InstalledApp
import cn.norlive.focus.guard.AccessibilityHelper
import cn.norlive.focus.guard.GuardRules
import cn.norlive.focus.timer.TimerAlarmReceiver
import cn.norlive.focus.timer.TimerAlertHelper
import cn.norlive.focus.ui.theme.FocusTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun FocusApp(
    statusRefreshToken: Int,
    openTimerToken: Int,
    redirectNotice: String?,
    onDismissRedirectNotice: () -> Unit,
    onExportCsv: (filename: String, content: String) -> Unit,
    onThemeChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val state by FocusStore.state.collectAsState()
    var currentTab by remember { mutableIntStateOf(0) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var installedApps by remember { mutableStateOf<List<InstalledApp>>(emptyList()) }
    var showQuickAddTask by remember { mutableStateOf(false) }

    LaunchedEffect(state.settings.darkTheme) {
        onThemeChanged(state.settings.darkTheme)
    }

    LaunchedEffect(openTimerToken) {
        if (openTimerToken > 0) currentTab = 0
    }

    // 1-second UI ticker for smooth countdown & live service status refresh.
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            if (FocusStore.state.value.timer.isRunning &&
                FocusStore.state.value.timer.endTimeMillis <= nowMillis
            ) {
                FocusStore.completeTimerIfDue(context, FocusStore.state.value.timer.endTimeMillis)
            }
            delay(500L)
        }
    }

    LaunchedEffect(statusRefreshToken) {
        installedApps = withContext(Dispatchers.IO) { queryInstalledApps(context) }
    }

    val guardStatus = remember(nowMillis, statusRefreshToken, state.guard, state.timer) {
        AccessibilityHelper.supervisionStatusLabel(context)
    }
    val ignoringBatteryOpt = remember(nowMillis, statusRefreshToken) {
        AccessibilityHelper.isIgnoringBatteryOptimizations(context)
    }
    val hasWriteSecure = remember(nowMillis, statusRefreshToken) {
        AccessibilityHelper.hasWriteSecureSettings(context)
    }
    val notificationsEnabled = remember(nowMillis, statusRefreshToken) {
        TimerAlertHelper.areNotificationsEnabled(context)
    }
    val exactAlarmAllowed = remember(nowMillis, statusRefreshToken) {
        TimerAlarmReceiver.canScheduleExact(context)
    }

    val appLabelMap = remember(installedApps) {
        installedApps.associate { it.packageName to it.label }
    }
    val appLabelResolver: (String) -> String = remember(appLabelMap) {
        { pkg: String ->
            when {
                GuardRules.isBilibili(pkg) -> "哔哩哔哩"
                appLabelMap.containsKey(pkg) -> appLabelMap[pkg]!!
                else -> pkg
            }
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
                        Triple(3, "监督", Icons.Default.Shield),
                        Triple(4, "设置", Icons.Default.Settings)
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
                        guardStatus = guardStatus,
                        redirectNotice = redirectNotice,
                        notificationsEnabled = notificationsEnabled,
                        onDismissRedirectNotice = onDismissRedirectNotice,
                        onSwitchMode = { FocusStore.switchMode(context, it) },
                        onToggleStartPause = {
                            if (state.timer.isRunning) FocusStore.pauseTimer(context)
                            else FocusStore.startTimer(context)
                        },
                        onReset = { FocusStore.resetTimer(context) },
                        onResumeGuard = { FocusStore.resumeSupervisionForCurrentRound(context) },
                        onOpenSupervision = { currentTab = 3 },
                        onOpenNotifications = { AccessibilityHelper.openNotificationSettings(context) },
                        onSelectTask = { FocusStore.selectTask(context, it) },
                        onToggleTaskDone = { id, done -> FocusStore.toggleTaskDone(context, id, done) },
                        onAddTask = { showQuickAddTask = true }
                    )

                    1 -> TasksScreen(
                        state = state,
                        onSelectTask = { FocusStore.selectTask(context, it) },
                        onToggleDone = { id, done -> FocusStore.toggleTaskDone(context, id, done) },
                        onSaveTask = { id, name, est, kw, courses ->
                            FocusStore.upsertTask(context, id, name, est, kw, courses)
                        },
                        onDeleteTask = { FocusStore.deleteTask(context, it) }
                    )

                    2 -> StatsScreen(
                        state = state,
                        appLabelResolver = appLabelResolver
                    )

                    3 -> SupervisionScreen(
                        state = state,
                        guardStatus = guardStatus,
                        ignoringBatteryOpt = ignoringBatteryOpt,
                        hasWriteSecureSettings = hasWriteSecure,
                        installedApps = installedApps,
                        appLabelResolver = appLabelResolver,
                        onToggleGuardEnabled = { FocusStore.setGuardEnabled(context, it) },
                        onOpenAccessibilitySettings = { AccessibilityHelper.openAccessibilitySettings(context) },
                        onRequestIgnoreBatteryOpt = { AccessibilityHelper.requestIgnoreBatteryOptimizations(context) },
                        onOpenBackgroundPopupPerms = { AccessibilityHelper.openBackgroundPopupPermissions(context) },
                        onOpenNotificationSettings = { AccessibilityHelper.openNotificationSettings(context) },
                        onResumeRound = { FocusStore.resumeSupervisionForCurrentRound(context) },
                        onTryAutoRestoreA11y = {
                            val ok = AccessibilityHelper.tryAutoRestoreAccessibility(context, forceRestart = true)
                            Toast.makeText(
                                context,
                                if (ok) "已请求恢复无障碍服务" else "未获得 WRITE_SECURE_SETTINGS 权限",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onCopyText = { label, text ->
                            val cm = context.getSystemService(ClipboardManager::class.java)
                            cm?.setPrimaryClip(ClipData.newPlainText(label, text))
                            Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
                        },
                        onSaveRule = { FocusStore.upsertRule(context, it) },
                        onToggleRule = { pkg, enabled -> FocusStore.toggleRuleEnabled(context, pkg, enabled) },
                        onDeleteRule = { FocusStore.deleteRule(context, it) }
                    )

                    4 -> SettingsScreen(
                        state = state,
                        exactAlarmAllowed = exactAlarmAllowed,
                        onUpdateSettings = { FocusStore.updateSettings(context, it) },
                        onTestVibration = {
                            val ok = TimerAlertHelper.testVibration(context)
                            Toast.makeText(
                                context,
                                if (ok) "已触发结束震动波形" else "当前设备不支持震动或系统已禁用震动",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        onOpenNotifications = { AccessibilityHelper.openNotificationSettings(context) },
                        onOpenExactAlarmSettings = { AccessibilityHelper.openExactAlarmSettings(context) },
                        onExportFocusCsv = {
                            val today = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
                            onExportCsv("Focus-统计-$today.csv", FocusStore.buildFocusCsv(state.records))
                        },
                        onExportGuardCsv = {
                            val today = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())
                            onExportCsv(
                                "Focus-监督-$today.csv",
                                FocusStore.buildDistractionCsv(state.distractionLogs, appLabelResolver)
                            )
                        }
                    )
                }
            }
        }

        if (showQuickAddTask) {
            TaskEditorDialog(
                initial = null,
                onDismiss = { showQuickAddTask = false },
                onSave = { name, est, kw, courses ->
                    FocusStore.upsertTask(context, null, name, est, kw, courses)
                    showQuickAddTask = false
                },
                onDelete = null
            )
        }
    }
}

private fun queryInstalledApps(context: Context): List<InstalledApp> {
    val pm = context.packageManager
    val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
    val homePkg = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        ?.activityInfo?.packageName.orEmpty()
    val excluded = setOf(
        homePkg,
        context.packageName,
        "com.android.settings",
        "com.android.systemui"
    )
    val seen = HashSet<String>()
    val result = mutableListOf<InstalledApp>()
    val list = try {
        pm.queryIntentActivities(launcherIntent, 0)
    } catch (_: RuntimeException) {
        emptyList()
    }
    for (info in list) {
        val pkg = info.activityInfo?.packageName ?: continue
        if (pkg in excluded || !seen.add(pkg)) continue
        val label = try {
            info.loadLabel(pm).toString()
        } catch (_: RuntimeException) {
            pkg
        }
        result.add(InstalledApp(packageName = pkg, label = label))
    }
    result.sortBy { it.label.lowercase(Locale.ROOT) }
    return result
}
