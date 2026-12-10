package cn.norlive.focus

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.timer.FocusSessionService
import cn.norlive.focus.timer.TimerAlertHelper
import cn.norlive.focus.ui.FocusApp
import java.nio.charset.StandardCharsets

class MainActivity : ComponentActivity() {

    private var statusRefreshToken by mutableIntStateOf(0)
    private var openTimerToken by mutableIntStateOf(0)
    private var pendingCsvContent: String? = null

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

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (intent?.action == ACTION_OPEN_TIMER) {
            openTimerToken++
        }

        setContent {
            FocusApp(
                statusRefreshToken = statusRefreshToken,
                openTimerToken = openTimerToken,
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
        statusRefreshToken++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_OPEN_TIMER) {
            openTimerToken++
        }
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

    companion object {
        const val ACTION_OPEN_TIMER = "cn.norlive.focus.action.OPEN_TIMER"
    }
}
