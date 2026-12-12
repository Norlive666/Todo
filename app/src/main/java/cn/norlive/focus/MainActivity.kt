package cn.norlive.focus

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    private var pendingExportContent: String? = null
    private var pendingExportLabel: String = "数据"

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        statusRefreshToken++
    }

    private val createCsvLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        writePendingExport(uri)
    }

    private val createJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        writePendingExport(uri)
    }

    private val openCsvLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader(StandardCharsets.UTF_8)?.use {
                        it.readText()
                    } ?: error("无法读取文件")
                    FocusStore.importFocusCsv(applicationContext, text)
                }
                val msg = when {
                    result.importedRecords > 0 && result.skippedDuplicates > 0 ->
                        "成功导入 ${result.importedRecords} 条记录（跳过 ${result.skippedDuplicates} 条重复）"
                    result.importedRecords > 0 ->
                        "成功导入 ${result.importedRecords} 条专注记录"
                    result.skippedDuplicates > 0 ->
                        "文件中 ${result.skippedDuplicates} 条记录均已存在，未重复导入"
                    else ->
                        "未识别到有效记录，请选择 Focus 导出的 CSV 文件"
                }
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "CSV 导入失败，请检查文件格式", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val openBackupJsonLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val text = contentResolver.openInputStream(uri)?.bufferedReader(StandardCharsets.UTF_8)?.use {
                        it.readText()
                    } ?: error("无法读取文件")
                    FocusStore.importBackupJson(applicationContext, text)
                }
                val msg = "备份已恢复：新增 ${result.importedTasks} 项任务、${result.importedRecords} 条记录" +
                    if (result.skippedDuplicates > 0) "（跳过 ${result.skippedDuplicates} 条重复）" else ""
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "备份导入失败，请选择有效的 Focus JSON 备份文件", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun writePendingExport(uri: android.net.Uri?) {
        val content = pendingExportContent
        val label = pendingExportLabel
        pendingExportContent = null
        if (uri == null || content == null) return
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    contentResolver.openOutputStream(uri, "wt")?.bufferedWriter(StandardCharsets.UTF_8)?.use {
                        it.write(content)
                    } ?: error("无法打开文件")
                }
                Toast.makeText(this@MainActivity, "${label}已导出", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, "导出失败，请重试", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
                    pendingExportContent = content
                    pendingExportLabel = "统计 CSV "
                    try {
                        createCsvLauncher.launch(filename)
                    } catch (_: Exception) {
                        pendingExportContent = null
                        Toast.makeText(this@MainActivity, "找不到文件保存工具", Toast.LENGTH_LONG).show()
                    }
                },
                onImportCsv = {
                    try {
                        openCsvLauncher.launch(arrayOf("text/*", "application/csv", "application/octet-stream", "application/vnd.ms-excel"))
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "找不到文件选择器", Toast.LENGTH_LONG).show()
                    }
                },
                onExportBackupJson = { filename, content ->
                    pendingExportContent = content
                    pendingExportLabel = "完整备份"
                    try {
                        createJsonLauncher.launch(filename)
                    } catch (_: Exception) {
                        pendingExportContent = null
                        Toast.makeText(this@MainActivity, "找不到文件保存工具", Toast.LENGTH_LONG).show()
                    }
                },
                onImportBackupJson = {
                    try {
                        openBackupJsonLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "找不到文件选择器", Toast.LENGTH_LONG).show()
                    }
                },
                onThemeChanged = { dark -> applySystemBarColors(dark) }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        FocusStore.execute(this) {
            FocusStore.completeTimerIfDue(it)
            FocusSessionService.sync(it)
            cn.norlive.focus.widget.FocusWidget.refresh(it, FocusStore.state.value)
        }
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
