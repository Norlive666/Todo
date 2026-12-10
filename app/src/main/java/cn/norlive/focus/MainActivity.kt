package cn.norlive.focus

import android.Manifest
import android.app.ActivityManager
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.guard.AccessibilityHelper
import cn.norlive.focus.timer.FocusSessionService
import cn.norlive.focus.timer.TimerAlertHelper
import cn.norlive.focus.ui.FocusApp
import java.nio.charset.StandardCharsets

class MainActivity : ComponentActivity() {

    private var statusRefreshToken by mutableIntStateOf(0)
    private var openTimerToken by mutableIntStateOf(0)
    private var redirectNotice by mutableStateOf<String?>(null)
    private var pendingCsvContent: String? = null

    private val a11ySettingsObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            statusRefreshToken++
        }
    }

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        statusRefreshToken++
    }

    private val createCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        val content = pendingCsvContent
        pendingCsvContent = null
        if (uri == null || content == null) return@registerForActivityResult
        try {
            contentResolver.openOutputStream(uri, "wt")?.use { out ->
                out.write(content.toByteArray(StandardCharsets.UTF_8))
            } ?: throw IllegalStateException("Cannot open destination")
            Toast.makeText(this, "统计数据已导出", Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "导出失败，请重试", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FocusStore.init(this)
        TimerAlertHelper.createChannels(this)
        recordLastProcessExit()

        try {
            contentResolver.registerContentObserver(
                Settings.Secure.getUriFor(Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES),
                false,
                a11ySettingsObserver
            )
        } catch (_: RuntimeException) {
            // Ignore on restricted profiles
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        handleNavigationIntent(intent)

        setContent {
            FocusApp(
                statusRefreshToken = statusRefreshToken,
                openTimerToken = openTimerToken,
                redirectNotice = redirectNotice,
                onDismissRedirectNotice = { redirectNotice = null },
                onExportCsv = { filename, content ->
                    pendingCsvContent = content
                    try {
                        createCsvLauncher.launch(filename)
                    } catch (_: Exception) {
                        pendingCsvContent = null
                        Toast.makeText(this, "找不到文件保存工具", Toast.LENGTH_LONG).show()
                    }
                },
                onThemeChanged = { dark -> applySystemBarColors(dark) }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        FocusStore.init(this)
        FocusStore.completeTimerIfDue(this)
        FocusSessionService.sync(this)
        if (FocusStore.state.value.guard.enabled && !AccessibilityHelper.isServiceConnected()) {
            AccessibilityHelper.tryAutoRestoreAccessibility(this)
        }
        statusRefreshToken++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNavigationIntent(intent)
    }

    private fun handleNavigationIntent(intent: Intent?) {
        when (intent?.action) {
            ACTION_OPEN_TIMER -> openTimerToken++
            ACTION_GUARD_REDIRECT -> {
                openTimerToken++
                val app = intent.getStringExtra(EXTRA_BLOCKED_APP).orEmpty()
                val reason = intent.getStringExtra(EXTRA_BLOCKED_REASON).orEmpty()
                redirectNotice = if (app.isNotBlank()) {
                    "已拦截 $app · $reason，回到专注"
                } else {
                    "已拦截分心应用，回到专注"
                }
            }
        }
    }

    override fun onDestroy() {
        try {
            contentResolver.unregisterContentObserver(a11ySettingsObserver)
        } catch (_: RuntimeException) {
            // Ignore
        }
        super.onDestroy()
    }

    @Suppress("DEPRECATION")
    private fun applySystemBarColors(dark: Boolean) {
        val barColor = if (dark) 0xFF16171A.toInt() else 0xFFF5F3EE.toInt()
        window.statusBarColor = barColor
        window.navigationBarColor = barColor
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }

    private fun recordLastProcessExit() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        try {
            val am = getSystemService(ActivityManager::class.java) ?: return
            val exits = am.getHistoricalProcessExitReasons(null, 0, 1)
            if (exits.isEmpty()) return
            val last = exits[0]
            if (last.timestamp <= FocusStore.getLastReportedExit(this)) return
            val details = last.description.orEmpty()
            val extra = if (details.contains("SwipeUpClean")) "（SwipeUpClean）" else ""
            val a11yState = if (AccessibilityHelper.isAuthorized(this)) "开启" else "关闭"
            FocusStore.addDiagnostic(
                this,
                "上次进程退出 · 原因码 ${last.reason}$extra · 无障碍授权$a11yState"
            )
            FocusStore.setLastReportedExit(this, last.timestamp)
        } catch (_: RuntimeException) {
            // Ignore on OEM ROMs restricting exit info
        }
    }

    companion object {
        const val ACTION_OPEN_TIMER = "cn.norlive.focus.action.OPEN_TIMER"
        const val ACTION_GUARD_REDIRECT = "cn.norlive.focus.action.GUARD_REDIRECT"
        const val EXTRA_BLOCKED_APP = "blocked_app"
        const val EXTRA_BLOCKED_REASON = "blocked_reason"
    }
}
