package cn.norlive.focus.guard

import android.accessibilityservice.AccessibilityService
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
import cn.norlive.focus.MainActivity
import cn.norlive.focus.data.DistractionLog
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.GuardAction
import cn.norlive.focus.data.GuardScope
import cn.norlive.focus.timer.FocusSessionService
import cn.norlive.focus.timer.TimerAlertHelper
import java.util.Locale

/**
 * Pure-native Accessibility supervision engine combining open-source best practices from:
 * - Reef (BlockerService): event-driven STATE + CONTENT handling, rootInActiveWindow priority,
 *   immediate package-transition reset, screen on/off awareness, START_STICKY + onUnbind/onRebind.
 * - Mindful (MindfulAccessibilityService): screen lock/unlock pause/resume, scroll monitoring.
 * - GKD (A11yService / ForegroundWindowTracker): TYPE_APPLICATION window priority, live root
 *   authority over window-ID cache, automatic foreground service synchronization on connect.
 */
class FocusAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val windowState = GuardWindowState()
    private val launcherPackages = mutableSetOf<String>()

    private var screenReceiverRegistered = false
    private var loopScheduled = false
    private var recheckPending = false
    private var lastContentInspectAt = 0L

    private var currentPackage = ""
    private var currentWindow = -1
    private val lastActivityByPackage = mutableMapOf<String, String>()
    private var pendingHintPackage = ""
    private var pendingHintAtUptime = 0L

    private var episodePackage = ""
    private var episodeReason = ""
    private var episodeActionId = GuardAction.OPEN_FOCUS.id
    private var episodeStartMillis = 0L
    private var episodeLastSeenMillis = 0L

    private var lastActionKey = ""
    private var lastActionElapsedMs = 0L
    private var lastDecision = ""

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    stopFallbackLoop()
                    handler.removeCallbacks(recheckRunnable)
                    handler.removeCallbacks(followUpRecheckRunnable)
                    recheckPending = false
                    endEpisode()
                    decision("屏幕已关闭，暂停监督轮询")
                }

                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT -> {
                    refreshMonitoring()
                    scheduleImmediateRecheck()
                }
            }
        }
    }

    private val recheckRunnable = Runnable {
        recheckPending = false
        try {
            inspect()
        } catch (error: RuntimeException) {
            decision("监督检查异常 · ${error.javaClass.simpleName}")
            endEpisode()
        }
    }

    private val followUpRecheckRunnable = Runnable {
        if (!isConnected) return@Runnable
        if (!FocusStore.isSupervisionActive(this)) return@Runnable
        if (!AccessibilityHelper.isScreenInteractiveAndUnlocked(this)) return@Runnable
        recheckRunnable.run()
    }

    private val fallbackLoopRunnable = object : Runnable {
        override fun run() {
            loopScheduled = false
            if (!isConnected) return
            if (!FocusStore.isSupervisionActive(this@FocusAccessibilityService)) {
                endEpisode()
                windowState.clear()
                return
            }
            if (!AccessibilityHelper.isScreenInteractiveAndUnlocked(this@FocusAccessibilityService)) {
                endEpisode()
                return
            }
            recheckRunnable.run()
            if (isConnected &&
                FocusStore.isSupervisionActive(this@FocusAccessibilityService) &&
                AccessibilityHelper.isScreenInteractiveAndUnlocked(this@FocusAccessibilityService)
            ) {
                loopScheduled = true
                handler.postDelayed(this, FALLBACK_POLL_INTERVAL_MS)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        attachConnection("无障碍服务已连接")
    }

    override fun onRebind(intent: Intent?) {
        super.onRebind(intent)
        attachConnection("无障碍服务已重新绑定")
    }

    private fun attachConnection(logMessage: String) {
        FocusStore.init(this)
        instance = this
        isConnected = true
        refreshLauncherPackages()
        registerScreenReceiver()
        FocusStore.addDiagnostic(this, logMessage)
        FocusSessionService.sync(this)
        refreshMonitoring()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        FocusStore.init(this)
        if (!FocusStore.isSupervisionActive(this)) return
        if (!AccessibilityHelper.isScreenInteractiveAndUnlocked(this)) return

        val type = event.eventType
        val winId = event.windowId
        val eventPkg = event.packageName?.toString().orEmpty()
        val nowUptime = SystemClock.uptimeMillis()

        when (type) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
                    (event.windowChanges and AccessibilityEvent.WINDOWS_CHANGE_REMOVED) != 0 &&
                    winId >= 0
                ) {
                    windowState.remove(winId)
                    if (windowState.isForeground(winId)) endEpisode()
                    if (winId == currentWindow) {
                        currentWindow = -1
                        currentPackage = ""
                    }
                }
                ensureFallbackLoop()
                scheduleImmediateRecheck(scheduleFollowUp = true)
            }

            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                if (eventPkg.isNotEmpty()) {
                    val pkgChanged = windowState.observeState(winId, eventPkg, nowUptime)
                    if (pkgChanged) {
                        endEpisode()
                    }
                    currentPackage = eventPkg
                    if (winId >= 0) currentWindow = winId
                    val cls = event.className?.toString().orEmpty()
                    if (isRealActivityClass(cls)) {
                        // Remember each app's top Activity across Focus redirects so warm re-entry
                        // to e.g. Bilibili StoryVideoActivity still matches immediately!
                        lastActivityByPackage[eventPkg] = cls
                    }
                    if (!isExcluded(eventPkg)) {
                        pendingHintPackage = eventPkg
                        pendingHintAtUptime = nowUptime
                    } else {
                        pendingHintPackage = ""
                        pendingHintAtUptime = 0L
                        endEpisode()
                    }
                }
                ensureFallbackLoop()
                scheduleImmediateRecheck(scheduleFollowUp = true)
            }

            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
                    event.contentChangeTypes == AccessibilityEvent.CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION
                ) {
                    return
                }
                if (eventPkg.isNotEmpty() && isExcluded(eventPkg)) return
                val hasActiveRule = eventPkg.isNotEmpty() &&
                    FocusStore.state.value.guard.rules[eventPkg]?.enabled == true
                val prevFg = windowState.currentForegroundPackage()
                val prevExcluded = prevFg.isEmpty() || isExcluded(prevFg)
                // Never drop content events from a supervised app or after being on Launcher/Focus!
                if (!hasActiveRule && eventPkg.isNotEmpty() &&
                    windowState.isStaleContentEvent(eventPkg, nowUptime, prevExcluded)
                ) {
                    return
                }
                if (hasActiveRule) {
                    pendingHintPackage = eventPkg
                    pendingHintAtUptime = nowUptime
                }
                ensureFallbackLoop()
                scheduleThrottledContentRecheck()
            }
        }
    }

    override fun onInterrupt() {
        FocusStore.addDiagnostic(this, "无障碍服务反馈被系统中断")
        endEpisode()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        detachConnection("无障碍服务已解绑")
        return true
    }

    override fun onDestroy() {
        detachConnection("无障碍服务已销毁")
        super.onDestroy()
    }

    private fun detachConnection(logMessage: String) {
        if (isConnected) {
            FocusStore.addDiagnostic(this, logMessage)
        }
        isConnected = false
        if (instance === this) instance = null
        unregisterScreenReceiver()
        stopFallbackLoop()
        handler.removeCallbacks(recheckRunnable)
        handler.removeCallbacks(followUpRecheckRunnable)
        recheckPending = false
        windowState.clear()
        endEpisode()
    }

    private fun registerScreenReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            screenReceiverRegistered = true
        } catch (_: RuntimeException) {
            screenReceiverRegistered = false
        }
    }

    private fun unregisterScreenReceiver() {
        if (!screenReceiverRegistered) return
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: IllegalArgumentException) {
            // Already unregistered
        }
        screenReceiverRegistered = false
    }

    private fun refreshMonitoring() {
        handler.removeCallbacks(recheckRunnable)
        handler.removeCallbacks(followUpRecheckRunnable)
        recheckPending = false
        stopFallbackLoop()
        if (!isConnected) return
        if (FocusStore.isSupervisionActive(this) && AccessibilityHelper.isScreenInteractiveAndUnlocked(this)) {
            scheduleImmediateRecheck()
            ensureFallbackLoop()
        } else {
            endEpisode()
            windowState.clear()
            currentPackage = ""
            currentWindow = -1
            lastActivityByPackage.clear()
            pendingHintPackage = ""
            pendingHintAtUptime = 0L
        }
    }

    private fun onHeartbeatFromForegroundService() {
        if (!isConnected) return
        if (!FocusStore.isSupervisionActive(this)) return
        if (!AccessibilityHelper.isScreenInteractiveAndUnlocked(this)) return
        ensureFallbackLoop()
        if (!recheckPending) {
            scheduleImmediateRecheck()
        }
    }

    private fun ensureFallbackLoop() {
        if (loopScheduled || !isConnected) return
        if (!FocusStore.isSupervisionActive(this)) return
        if (!AccessibilityHelper.isScreenInteractiveAndUnlocked(this)) return
        loopScheduled = true
        handler.postDelayed(fallbackLoopRunnable, FALLBACK_POLL_INTERVAL_MS)
    }

    private fun stopFallbackLoop() {
        handler.removeCallbacks(fallbackLoopRunnable)
        loopScheduled = false
    }

    private fun scheduleImmediateRecheck(scheduleFollowUp: Boolean = false) {
        handler.removeCallbacks(recheckRunnable)
        recheckPending = true
        handler.post(recheckRunnable)
        if (scheduleFollowUp) {
            handler.removeCallbacks(followUpRecheckRunnable)
            handler.postDelayed(followUpRecheckRunnable, LAUNCH_FOLLOWUP_DELAY_MS)
        }
    }

    private fun scheduleThrottledContentRecheck() {
        if (recheckPending) return
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastContentInspectAt
        val delayMs = (CONTENT_THROTTLE_MS - elapsed).coerceAtLeast(0L)
        recheckPending = true
        lastContentInspectAt = now + delayMs
        if (delayMs == 0L) {
            handler.post(recheckRunnable)
        } else {
            handler.postDelayed(recheckRunnable, delayMs)
        }
    }

    private fun refreshLauncherPackages() {
        launcherPackages.clear()
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = packageManager.queryIntentActivities(homeIntent, 0)
            for (info in resolved) {
                info.activityInfo?.packageName?.let { launcherPackages.add(it) }
            }
            val defaultHome = packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            defaultHome?.activityInfo?.packageName?.let { launcherPackages.add(it) }
        } catch (_: RuntimeException) {
            // Fallback set below covers major launchers
        }
        launcherPackages.addAll(KNOWN_LAUNCHERS)
    }

    private fun isExcluded(pkg: String): Boolean {
        if (pkg.isEmpty()) return true
        if (launcherPackages.isEmpty()) refreshLauncherPackages()
        return pkg == packageName ||
            pkg == "com.android.settings" ||
            pkg == "com.android.systemui" ||
            pkg == "com.android.permissioncontroller" ||
            pkg == "com.lbe.security.miui" ||
            pkg in launcherPackages
    }

    private fun isSystemOverlayPackage(pkg: String): Boolean =
        pkg == "com.android.systemui" || pkg.contains("inputmethod") || pkg.contains("keyboard")

    private fun pickApplicationWindow(list: List<AccessibilityWindowInfo>): AccessibilityWindowInfo? {
        var bestFocused: AccessibilityWindowInfo? = null
        var bestActive: AccessibilityWindowInfo? = null
        var bestTopLayer: AccessibilityWindowInfo? = null

        for (w in list) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            if (w.isFocused) {
                if (bestFocused == null || w.layer > bestFocused.layer) bestFocused = w
            }
            if (w.isActive) {
                if (bestActive == null || w.layer > bestActive.layer) bestActive = w
            }
            if (bestTopLayer == null || w.layer > bestTopLayer.layer) {
                bestTopLayer = w
            }
        }
        if (bestFocused != null) return bestFocused
        if (bestActive != null) return bestActive
        if (isSystemShadeCovering(list)) return null
        return bestTopLayer
    }

    private fun isSystemShadeCovering(list: List<AccessibilityWindowInfo>): Boolean {
        return list.any { w ->
            w.type == AccessibilityWindowInfo.TYPE_SYSTEM && w.isFocused && w.isActive
        }
    }

    private fun resolveLiveForegroundPackageFast(): String {
        val activeRoot = try {
            rootInActiveWindow
        } catch (_: RuntimeException) {
            null
        }
        try {
            val activePkg = nodePackage(activeRoot)
            if (activePkg.isNotEmpty() && !isSystemOverlayPackage(activePkg)) {
                return activePkg
            }
        } finally {
            safeRecycle(activeRoot)
        }
        val list = try {
            super.getWindows() ?: emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        }
        try {
            val appWin = pickApplicationWindow(list) ?: return ""
            val root = try {
                appWin.root
            } catch (_: RuntimeException) {
                null
            }
            return try {
                nodePackage(root)
            } finally {
                safeRecycle(root)
            }
        } finally {
            for (w in list) safeRecycle(w)
        }
    }

    private fun inspect() {
        val status = AccessibilityHelper.supervisionStatusLabel(this)
        if (status != "监督中") {
            decision(status)
            endEpisode()
            windowState.clear()
            currentPackage = ""
            currentWindow = -1
            lastActivityByPackage.clear()
            pendingHintPackage = ""
            pendingHintAtUptime = 0L
            return
        }

        val state = FocusStore.state.value
        val windowList: List<AccessibilityWindowInfo> = try {
            super.getWindows() ?: emptyList()
        } catch (_: RuntimeException) {
            emptyList()
        }

        var root: AccessibilityNodeInfo? = null
        var pkg = ""
        var source = ""
        var reason: String? = null
        var action = GuardAction.OPEN_FOCUS
        var windowId = -1
        val nowWall = System.currentTimeMillis()
        val nowUptime = SystemClock.uptimeMillis()

        try {
            if (windowList.isNotEmpty()) {
                val liveAppIds = HashSet<Int>(windowList.size)
                for (w in windowList) {
                    if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                        liveAppIds.add(w.id)
                    }
                }
                if (liveAppIds.isNotEmpty()) {
                    windowState.pruneTo(liveAppIds)
                }
            }

            // 1) Authoritative live rootInActiveWindow first (Reef & Mindful pattern: avoids stale launcher in getWindows()).
            val activeRoot = try {
                rootInActiveWindow
            } catch (_: RuntimeException) {
                null
            }
            val activePkg = nodePackage(activeRoot)
            if (activePkg.isNotEmpty() && !isSystemOverlayPackage(activePkg)) {
                root = activeRoot
                pkg = activePkg
                windowId = activeRoot?.windowId ?: -1
                source = "活动根节点"
                if (windowId >= 0) windowState.remember(windowId, pkg)
            } else {
                safeRecycle(activeRoot)
            }

            // 2) Topmost TYPE_APPLICATION window from getWindows() (handles IME / Toast / gesture bar overlay).
            val appWindow = pickApplicationWindow(windowList)
            if (pkg.isEmpty()) {
                if (appWindow == null && windowList.isNotEmpty() && isSystemShadeCovering(windowList)) {
                    decision("当前为系统遮罩窗口，等待应用窗口")
                    return
                }
                if (appWindow != null) {
                    windowId = appWindow.id
                    val winRoot = try {
                        appWindow.root
                    } catch (_: RuntimeException) {
                        null
                    }
                    val winPkg = nodePackage(winRoot)
                    if (winPkg.isNotEmpty()) {
                        root = winRoot
                        pkg = winPkg
                        source = "窗口根节点"
                        windowState.remember(windowId, pkg)
                    } else {
                        safeRecycle(winRoot)
                    }
                }
            }

            // 3) Fresh non-excluded hint from TYPE_WINDOW_STATE_CHANGED / supervised content event
            //    (catches app launch immediately during HyperOS launch animation while Launcher still lingers).
            val hintFresh = pendingHintPackage.isNotEmpty() &&
                nowUptime - pendingHintAtUptime <= LAUNCH_HINT_TTL_MS
            if ((pkg.isEmpty() || pkg in launcherPackages) && hintFresh) {
                val hintRule = state.guard.rules[pendingHintPackage]
                if (hintRule != null && hintRule.enabled && hintRule.scope == GuardScope.APP) {
                    pkg = pendingHintPackage
                    source = "启动事件直检"
                }
            }

            // 4) Pruned window-ID cache & recent state event fallbacks.
            if (pkg.isEmpty() && windowId >= 0) {
                pkg = windowState.packageFor(windowId)
                if (pkg.isNotEmpty()) source = "窗口缓存"
            }
            if (pkg.isEmpty()) {
                val recentWin = windowState.recentWindow(nowUptime)
                if (recentWin >= 0) {
                    windowId = recentWin
                    pkg = windowState.packageFor(recentWin)
                    if (pkg.isNotEmpty()) source = "近期窗口事件"
                }
            }
            if (pkg.isEmpty()) {
                pkg = windowState.recentPackage(nowUptime)
                if (pkg.isNotEmpty()) source = "近期应用事件"
            }

            if (pkg.isEmpty()) {
                decision("监督中 · 暂未取得前台应用包名")
                return
            }

            if (windowState.enter(windowId, pkg)) {
                endEpisode()
            }

            if (isExcluded(pkg)) {
                decision("离开受监督应用 · 当前为桌面、系统或 Focus")
                endEpisode()
                return
            }

            val rule = state.guard.rules[pkg]
            if (rule == null || !rule.enabled) {
                decision("当前应用无启用规则 · $pkg")
                endEpisode()
                return
            }

            action = rule.action
            if (rule.scope != GuardScope.APP && root == null && appWindow != null) {
                root = try {
                    appWindow.root
                } catch (_: RuntimeException) {
                    null
                }
            }

            val ownRoot = root != null && pkg == nodePackage(root)
            reason = when (rule.scope) {
                GuardScope.APP -> "限制应用"
                GuardScope.KEYWORD -> {
                    if (ownRoot && pageMatches(root!!, rule.words, 0, intArrayOf(0))) {
                        "指定页面关键词"
                    } else {
                        null
                    }
                }

                GuardScope.BILI -> {
                    if (GuardRules.isBilibili(pkg)) {
                        val page = BiliPageSignals()
                        if (ownRoot) collectBiliSignals(root!!, page, 0)
                        // If main bottom nav tabs ("首页"/"动态"/"我的") are visible, Bilibili is on MainActivity,
                        // so clear any stale StoryVideoActivity remembered from before.
                        if (page.isMainBottomNavVisible()) {
                            val remembered = lastActivityByPackage[pkg].orEmpty()
                            if (GuardRules.isBiliShortActivity(remembered)) {
                                lastActivityByPackage[pkg] = "tv.danmaku.bili.MainActivityV2"
                            }
                        }
                        val cls = lastActivityByPackage[pkg].orEmpty().lowercase(Locale.ROOT)
                        val isShort = GuardRules.isBiliShortActivity(cls) || page.shortPage
                        val isSearch = cls.contains("searchactivity") || page.search
                        val isVideo = GuardRules.isBiliVideoActivity(cls) || page.video
                        val isRecommend = page.recommend ||
                            (page.isMainBottomNavVisible() && page.selectedRecommendTab)
                        val kw = state.timer.activeTaskKeywords.ifBlank { rule.biliKeywords }
                        val courses = state.timer.activeTaskCourses.ifBlank { rule.biliCourses }
                        GuardRules.evaluateBilibili(
                            shortPage = isShort,
                            recommend = isRecommend,
                            comment = page.comment,
                            search = isSearch,
                            video = isVideo,
                            title = page.title,
                            visibleIds = page.ids,
                            blockShort = rule.biliShort,
                            blockRecommend = rule.biliRecommend,
                            blockComments = rule.biliComments,
                            allowSearch = rule.biliAllowSearch,
                            restrictVideo = rule.biliRestrictVideo,
                            keywords = kw,
                            courses = courses
                        )
                    } else {
                        null
                    }
                }
            }

            val actTag = lastActivityByPackage[pkg].orEmpty().substringAfterLast('.').let {
                if (it.isNotEmpty()) " [$it]" else ""
            }
            if (reason == null) {
                decision("$pkg$actTag · ${rule.scope.label}" + if (ownRoot) " · 页面未命中" else " · 无可用页面节点")
            } else {
                decision("$pkg$actTag · $source · 命中 $reason / ${action.label}")
            }
        } finally {
            safeRecycle(root)
            for (info in windowList) safeRecycle(info)
            if (reason == null) endEpisode()
        }

        val matchedReason = reason ?: return
        if (pkg != episodePackage || matchedReason != episodeReason || action.id != episodeActionId) {
            endEpisode()
            episodePackage = pkg
            episodeReason = matchedReason
            episodeActionId = action.id
            episodeStartMillis = nowWall
            episodeLastSeenMillis = nowWall
            writeEpisode()
        } else {
            episodeLastSeenMillis = nowWall
            writeEpisode()
        }

        val key = "$pkg/$matchedReason/${action.id}"
        val isRedirect = action == GuardAction.OPEN_FOCUS || action == GuardAction.EXIT_HOME
        val isExit = isRedirect || action == GuardAction.BACK
        val nowElapsed = SystemClock.elapsedRealtime()
        if ((!key.equals(lastActionKey) || (isExit && nowElapsed - lastActionElapsedMs >= EXIT_RETRY_COOLDOWN_MS)) &&
            (action != GuardAction.BACK || windowState.requestBack(nowElapsed)) &&
            (!isRedirect || windowState.requestRedirect(nowElapsed))
        ) {
            lastActionKey = key
            lastActionElapsedMs = nowElapsed
            pendingHintPackage = ""
            pendingHintAtUptime = 0L
            if (FocusStore.isSupervisionActive(this)) {
                val result = applyAction(action, pkg, matchedReason)
                FocusStore.addDiagnostic(this, "$pkg · ${action.label} · $result")
            }
        }
    }

    private fun applyAction(action: GuardAction, pkg: String, reason: String): String {
        if (action == GuardAction.RECORD) return "已记录"
        var fallbackPrefix = ""
        when (action) {
            GuardAction.OPEN_FOCUS -> return bringFocusToFront(pkg, reason)

            GuardAction.EXIT_HOME -> {
                if (performGlobalAction(GLOBAL_ACTION_HOME)) {
                    return "系统已接受返回桌面"
                }
                try {
                    val homeIntent = Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_HOME)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(homeIntent)
                    return "全局返回桌面失败，已启动桌面"
                } catch (_: ActivityNotFoundException) {
                    fallbackPrefix = "返回桌面失败，"
                } catch (_: SecurityException) {
                    fallbackPrefix = "返回桌面失败，"
                }
            }

            GuardAction.BACK -> {
                if (performGlobalAction(GLOBAL_ACTION_BACK)) {
                    return "系统已接受返回上一页"
                }
                fallbackPrefix = "返回上一页失败，"
            }

            GuardAction.NOTIFY -> {
                val label = resolveAppLabel(pkg)
                if (TimerAlertHelper.postGuardAlertNotification(this, label, reason)) {
                    return "已发送提醒通知"
                }
                fallbackPrefix = "通知不可用，"
            }

            GuardAction.TOAST,
            GuardAction.RECORD -> Unit
        }

        Toast.makeText(this, "专注监督：$reason，请返回学习", Toast.LENGTH_SHORT).show()
        return "${fallbackPrefix}已显示轻度提醒"
    }

    /**
     * Directly jumps back to Focus (MainActivity) when a supervised app/page is detected.
     * Verifies 450ms later whether Focus came to front; if HyperOS/MIUI blocked background pop-up,
     * falls back to GLOBAL_ACTION_HOME + high-priority reminder so blocking still succeeds.
     */
    private fun bringFocusToFront(pkg: String, reason: String): String {
        val appLabel = resolveAppLabel(pkg)
        val jumpIntent = Intent(this, MainActivity::class.java).apply {
            action = MainActivity.ACTION_GUARD_REDIRECT
            putExtra(MainActivity.EXTRA_BLOCKED_APP, appLabel)
            putExtra(MainActivity.EXTRA_BLOCKED_REASON, reason)
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        val launched = try {
            startActivity(jumpIntent)
            true
        } catch (_: RuntimeException) {
            false
        }

        handler.postDelayed({
            if (!isConnected || !FocusStore.isSupervisionActive(this)) return@postDelayed
            val livePkg = resolveLiveForegroundPackageFast()
            if (livePkg == pkg) {
                performGlobalAction(GLOBAL_ACTION_HOME)
                FocusStore.addDiagnostic(
                    this,
                    "$pkg · 跳回 Focus 被系统后台弹出策略拦截，已降级返回桌面（请在「后台弹出界面」权限中允许 Focus）"
                )
                TimerAlertHelper.postGuardAlertNotification(
                    this,
                    appLabel,
                    "$reason · 请开启「后台弹出界面」以自动跳回 Focus"
                )
            }
        }, REDIRECT_VERIFY_DELAY_MS)

        if (launched) return "已直接跳回 Focus"
        if (performGlobalAction(GLOBAL_ACTION_HOME)) return "跳回 Focus 失败，已降级返回桌面"
        Toast.makeText(this, "专注监督：$reason，请返回 Focus", Toast.LENGTH_SHORT).show()
        return "跳回 Focus 失败，已轻度提醒"
    }

    private fun resolveAppLabel(pkg: String): String {
        if (GuardRules.isBilibili(pkg)) return "哔哩哔哩"
        return try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            pkg
        }
    }

    private fun pageMatches(
        node: AccessibilityNodeInfo,
        words: String,
        depth: Int,
        visited: IntArray
    ): Boolean {
        if (depth > 25 || visited[0]++ >= 350 || !node.isVisibleToUser || node.isPassword || node.isEditable) {
            return false
        }
        if (GuardRules.match(node.text?.toString(), words) ||
            GuardRules.match(node.contentDescription?.toString(), words) ||
            GuardRules.match(node.viewIdResourceName, words)
        ) {
            return true
        }
        val count = node.childCount
        for (i in 0 until count) {
            if (visited[0] >= 350) break
            val child = node.getChild(i) ?: continue
            try {
                if (pageMatches(child, words, depth + 1, visited)) return true
            } finally {
                safeRecycle(child)
            }
        }
        return false
    }

    private fun isRealActivityClass(cls: String): Boolean {
        if (cls.isEmpty()) return false
        val lower = cls.lowercase(Locale.ROOT)
        if (lower.startsWith("android.widget.") || lower.startsWith("android.view.") || lower.startsWith("androidx.")) {
            return false
        }
        return lower.endsWith("activity") || lower.contains("activityv") || lower.contains("activity$")
    }

    private class BiliPageSignals {
        var shortPage = false
        var search = false
        var video = false
        var recommend = false
        var comment = false
        var hasHomeTab = false
        var hasDynamicTab = false
        var hasMineTab = false
        var selectedRecommendTab = false
        var nodes = 0
        var title = ""
        var ids = ""

        fun isMainBottomNavVisible(): Boolean =
            (if (hasHomeTab) 1 else 0) + (if (hasDynamicTab) 1 else 0) + (if (hasMineTab) 1 else 0) >= 2
    }

    private fun collectBiliSignals(node: AccessibilityNodeInfo, page: BiliPageSignals, depth: Int) {
        if (depth > 30 || page.nodes++ >= 700 || !node.isVisibleToUser || node.isPassword || node.isEditable) {
            return
        }
        val rawId = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
        val suffix = rawId.substringAfterLast('/')
        val textStr = node.text?.toString()?.trim().orEmpty()
        val descStr = node.contentDescription?.toString()?.trim().orEmpty()
        val label = textStr.ifEmpty { descStr }

        if (label == "首页") page.hasHomeTab = true
        if (label == "动态") page.hasDynamicTab = true
        if (label == "我的") page.hasMineTab = true
        if (node.isSelected && (label == "推荐" || label == "热门")) {
            page.selectedRecommendTab = true
        }
        if (node.isSelected && label == "评论") {
            page.comment = true
        }

        page.shortPage = page.shortPage ||
            GuardRules.isBiliShortView(suffix, node.isSelected, node.text, node.contentDescription)
        page.search = page.search || SEARCH_ID_REGEX.matches(suffix)
        page.recommend = page.recommend || RECOMMEND_ID_REGEX.matches(suffix)
        page.comment = page.comment || COMMENT_ID_REGEX.matches(suffix)
        if (VIDEO_TITLE_ID_REGEX.matches(suffix)) {
            page.video = true
            val text = node.text ?: node.contentDescription
            if (text != null && page.title.isEmpty()) page.title = text.toString()
        }
        if (VIDEO_BVID_REGEX.matches(suffix)) {
            val text = node.text
            if (text != null) page.ids += " $text"
        }
        page.video = page.video || VIDEO_ROOT_REGEX.matches(suffix)

        val count = node.childCount
        for (i in 0 until count) {
            if (page.nodes >= 700) break
            val child = node.getChild(i) ?: continue
            try {
                collectBiliSignals(child, page, depth + 1)
            } finally {
                safeRecycle(child)
            }
        }
    }

    private fun endEpisode() {
        if (episodeStartMillis != 0L) writeEpisode()
        episodeStartMillis = 0L
        episodeLastSeenMillis = 0L
        episodePackage = ""
        episodeReason = ""
        lastActionKey = ""
    }

    private fun writeEpisode() {
        if (episodeStartMillis == 0L) return
        val secs = ((episodeLastSeenMillis - episodeStartMillis) / 1000L).toInt().coerceAtLeast(0)
        FocusStore.upsertDistractionEpisode(
            this,
            DistractionLog(
                startMillis = episodeStartMillis,
                endMillis = episodeLastSeenMillis,
                seconds = secs,
                packageName = episodePackage,
                reason = episodeReason,
                actionId = episodeActionId
            )
        )
    }

    private fun decision(message: String) {
        if (message == lastDecision) return
        lastDecision = message
        FocusStore.addDiagnostic(this, message)
    }

    private fun nodePackage(node: AccessibilityNodeInfo?): String =
        node?.packageName?.toString().orEmpty()

    @Suppress("DEPRECATION")
    private fun safeRecycle(node: AccessibilityNodeInfo?) {
        if (node == null || Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        try {
            node.recycle()
        } catch (_: RuntimeException) {
            // Ignore already recycled
        }
    }

    @Suppress("DEPRECATION")
    private fun safeRecycle(window: AccessibilityWindowInfo?) {
        if (window == null || Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        try {
            window.recycle()
        } catch (_: RuntimeException) {
            // Ignore already recycled
        }
    }

    companion object {
        private const val CONTENT_THROTTLE_MS = 300L
        private const val LAUNCH_FOLLOWUP_DELAY_MS = 350L
        private const val LAUNCH_HINT_TTL_MS = 800L
        private const val REDIRECT_VERIFY_DELAY_MS = 450L
        private const val FALLBACK_POLL_INTERVAL_MS = 1200L
        private const val EXIT_RETRY_COOLDOWN_MS = 1500L

        private val SEARCH_ID_REGEX = Regex("search_(root|result_container|result_list|result_recycler)")
        private val RECOMMEND_ID_REGEX = Regex("(recommend|home_recommend|feed|pegasus)_(root|container|recycler|list|feed)")
        private val COMMENT_ID_REGEX = Regex("(comment|reply)_(root|dialog|panel|sheet|list|recycler|container)")
        private val VIDEO_TITLE_ID_REGEX = Regex("(video|archive|player|ugc|detail|video_detail)_title")
        private val VIDEO_BVID_REGEX = Regex("(video|archive|player|ugc|detail)_(bvid|bv_id|id)")
        private val VIDEO_ROOT_REGEX = Regex("(video_detail|video_player|player)_(root|container|view)")

        private val KNOWN_LAUNCHERS = setOf(
            "com.miui.home",
            "com.android.launcher",
            "com.android.launcher3",
            "com.google.android.apps.nexuslauncher",
            "com.huawei.android.launcher",
            "com.hihonor.android.launcher",
            "com.oppo.launcher",
            "com.bbk.launcher2",
            "com.sec.android.app.launcher"
        )

        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        private var instance: FocusAccessibilityService? = null

        fun notifyStateChanged() {
            val svc = instance ?: return
            svc.handler.post { svc.refreshMonitoring() }
        }

        fun requestHeartbeatCheck() {
            val svc = instance ?: return
            svc.handler.post { svc.onHeartbeatFromForegroundService() }
        }
    }
}
