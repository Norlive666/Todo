package cn.norlive.focus.guard

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityManager
import cn.norlive.focus.data.FocusStore

/**
 * Dual-check Accessibility status, Battery optimization whitelist, and GKD-style
 * WRITE_SECURE_SETTINGS auto-recovery helpers.
 */
object AccessibilityHelper {
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile
    private var pendingRestart = false

    fun serviceComponent(context: Context): ComponentName =
        ComponentName(context, FocusAccessibilityService::class.java)

    /**
     * Checks both Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES and AccessibilityManager
     * so status stays accurate across stock Android and OEM ROMs (HyperOS/MIUI/ColorOS).
     */
    fun isAuthorized(context: Context): Boolean {
        val target = serviceComponent(context)
        val enabledInSecure = isInSecureEnabledList(context, target)
        if (enabledInSecure) return true

        return try {
            val am = context.getSystemService(AccessibilityManager::class.java)
            am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                ?.any { info ->
                    val si = info.resolveInfo?.serviceInfo ?: return@any false
                    si.packageName == target.packageName && si.name == target.className
                } == true
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun isInSecureEnabledList(context: Context, target: ComponentName): Boolean {
        return try {
            val enabledFlag = Settings.Secure.getInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                0
            )
            val raw = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            if (enabledFlag == 0 && raw.isBlank()) return false
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(raw)
            while (splitter.hasNext()) {
                val item = splitter.next().trim()
                if (item.isEmpty()) continue
                val parsed = ComponentName.unflattenFromString(item)
                if (target == parsed) return true
            }
            false
        } catch (_: RuntimeException) {
            false
        }
    }

    fun isServiceConnected(): Boolean = FocusAccessibilityService.isConnected

    fun isScreenInteractiveAndUnlocked(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java)
        val km = context.getSystemService(KeyguardManager::class.java)
        return (pm?.isInteractive != false) && (km?.isKeyguardLocked != true)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun hasWriteSecureSettings(context: Context): Boolean {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun supervisionStatusLabel(context: Context): String {
        val state = FocusStore.state.value
        if (!isAuthorized(context)) return "未授权无障碍"
        if (!isServiceConnected()) return "已授权，服务未连接"
        if (!state.guard.enabled) return "监督总开关已关闭"
        if (!state.guard.hasEnabledRule()) return "未启用任何应用规则"
        val now = System.currentTimeMillis()
        if (!state.timer.isFocusSupervisionWindowActive(now)) {
            return if (state.timer.mode == cn.norlive.focus.data.TimerMode.FOCUS &&
                state.timer.endTimeMillis > now &&
                state.timer.endTimeMillis == state.timer.supervisionStoppedForEnd
            ) {
                "本轮监督已手动停止"
            } else {
                "等待专注计时开始"
            }
        }
        if (!isScreenInteractiveAndUnlocked(context)) return "等待屏幕解锁"
        return "监督中"
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openAppDetails(context)
        }
    }

    @SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizations(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            try {
                val fallback = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (_: ActivityNotFoundException) {
                openAppDetails(context)
            }
        }
    }

    fun openAppDetails(context: Context) {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // No-op if device lacks settings handler
        }
    }

    /**
     * Opens MIUI / HyperOS permission editor directly (for "后台弹出界面" & "自启动"),
     * falling back gracefully to standard App Details settings on other ROMs.
     */
    fun openBackgroundPopupPermissions(context: Context) {
        val miuiIntent = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            putExtra("extra_pkgname", context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(miuiIntent)
            return
        } catch (_: RuntimeException) {
            // Not MIUI / HyperOS or blocked -> fall back to App Details
        }
        openAppDetails(context)
    }

    fun openNotificationSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openAppDetails(context)
        }
    }

    fun openExactAlarmSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openAppDetails(context)
        }
    }

    /**
     * GKD-style automatic accessibility recovery when optional WRITE_SECURE_SETTINGS was granted via ADB.
     * - If stripped from ENABLED_ACCESSIBILITY_SERVICES: appends our component and sets ACCESSIBILITY_ENABLED=1.
     * - If present in settings but disconnected (Android crashed-service state): removes then re-adds after 1s
     *   to force AccessibilityManagerService to rebind.
     */
    fun tryAutoRestoreAccessibility(context: Context, forceRestart: Boolean = false): Boolean {
        val appContext = context.applicationContext
        if (!hasWriteSecureSettings(appContext)) return false
        val state = FocusStore.state.value
        if (!state.guard.enabled && !forceRestart) return false
        if (isServiceConnected() && !forceRestart) return true

        val target = serviceComponent(appContext)
        val alreadyListed = isInSecureEnabledList(appContext, target)
        return try {
            val currentList = readEnabledComponents(appContext)
            Settings.Secure.putInt(
                appContext.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                1
            )
            if (alreadyListed && !isServiceConnected()) {
                if (pendingRestart) return true
                pendingRestart = true
                currentList.removeAll { it == target }
                writeEnabledComponents(appContext, currentList)
                FocusStore.addDiagnostic(appContext, "检测到无障碍断连，正在自动重启绑定")
                mainHandler.postDelayed({
                    pendingRestart = false
                    try {
                        val refreshed = readEnabledComponents(appContext)
                        if (refreshed.none { it == target }) refreshed.add(target)
                        Settings.Secure.putInt(
                            appContext.contentResolver,
                            Settings.Secure.ACCESSIBILITY_ENABLED,
                            1
                        )
                        writeEnabledComponents(appContext, refreshed)
                        FocusStore.addDiagnostic(appContext, "已通过安全设置权限重新启用无障碍服务")
                    } catch (e: SecurityException) {
                        FocusStore.addDiagnostic(appContext, "自动恢复无障碍失败 · ${e.javaClass.simpleName}")
                    }
                }, 1000L)
                true
            } else {
                if (currentList.none { it == target }) {
                    currentList.add(target)
                    writeEnabledComponents(appContext, currentList)
                    FocusStore.addDiagnostic(appContext, "已通过安全设置权限自动恢复无障碍授权")
                }
                true
            }
        } catch (e: SecurityException) {
            FocusStore.addDiagnostic(appContext, "自动恢复无障碍失败 · ${e.javaClass.simpleName}")
            false
        }
    }

    private fun readEnabledComponents(context: Context): MutableList<ComponentName> {
        val list = mutableListOf<ComponentName>()
        val raw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return list
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(raw)
        while (splitter.hasNext()) {
            val entry = splitter.next().trim()
            if (entry.isEmpty()) continue
            ComponentName.unflattenFromString(entry)?.let { list.add(it) }
        }
        return list
    }

    private fun writeEnabledComponents(context: Context, components: List<ComponentName>) {
        val joined = components.distinct().joinToString(":") { it.flattenToString() }
        Settings.Secure.putString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            joined
        )
    }

    const val ADB_GRANT_COMMAND =
        "adb shell pm grant cn.norlive.focus android.permission.WRITE_SECURE_SETTINGS"
}
