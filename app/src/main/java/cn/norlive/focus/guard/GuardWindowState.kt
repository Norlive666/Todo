package cn.norlive.focus.guard

/**
 * Pure state machine tracking foreground window/package transitions, pruned window-ID caches,
 * stale background content-event filtering, and Back-action cooldowns.
 *
 * Inspired by Reef's BlockerService foreground tracking and GKD's ForegroundWindowTracker.
 */
class GuardWindowState {
    private val packages = LinkedHashMap<Int, String>()
    private var latestWindow = -1
    private var latestWindowAt = 0L
    private var latestStatePackage = ""
    private var latestStateAt = 0L
    private var foregroundWindow = -1
    private var foregroundPackage = ""
    private var nextBackAt = 0L
    private var nextRedirectAt = 0L

    /** Records a TYPE_WINDOW_STATE_CHANGED observation. Returns true if the foreground package changed. */
    fun observeState(windowId: Int, pkg: String, nowUptimeMs: Long): Boolean {
        if (pkg.isEmpty()) return false
        val packageChanged = latestStatePackage.isNotEmpty() && latestStatePackage != pkg
        latestStatePackage = pkg
        latestStateAt = nowUptimeMs
        if (windowId >= 0) {
            remember(windowId, pkg)
            latestWindow = windowId
            latestWindowAt = nowUptimeMs
        }
        return packageChanged
    }

    fun remember(windowId: Int, pkg: String) {
        if (windowId < 0 || pkg.isEmpty()) return
        if (!packages.containsKey(windowId) && packages.size >= MAX_CACHED_WINDOWS) {
            val oldest = packages.keys.iterator().next()
            packages.remove(oldest)
        }
        packages[windowId] = pkg
    }

    fun remove(windowId: Int) {
        if (windowId < 0) return
        packages.remove(windowId)
        if (latestWindow == windowId) latestWindow = -1
    }

    /** Removes cached entries for window IDs no longer present in the live getWindows() snapshot. */
    fun pruneTo(liveWindowIds: Set<Int>) {
        val iterator = packages.keys.iterator()
        while (iterator.hasNext()) {
            val id = iterator.next()
            if (id !in liveWindowIds) {
                iterator.remove()
                if (latestWindow == id) latestWindow = -1
            }
        }
    }

    fun packageFor(windowId: Int): String = packages[windowId] ?: ""

    fun recentWindow(nowUptimeMs: Long): Int =
        if (latestWindow >= 0 && nowUptimeMs - latestWindowAt <= RECENT_EVENT_WINDOW_MS) latestWindow else -1

    fun recentPackage(nowUptimeMs: Long): String =
        if (latestStatePackage.isNotEmpty() && nowUptimeMs - latestStateAt <= RECENT_EVENT_WINDOW_MS) {
            latestStatePackage
        } else {
            ""
        }

    /**
     * Filters stale TYPE_WINDOW_CONTENT_CHANGED events from background apps (same idea as Reef).
     * Never blocks when the known foreground is unknown or excluded (e.g. Launcher / Focus),
     * because warm-resuming a supervised app from Launcher often fires CONTENT_CHANGED before STATE_CHANGED.
     */
    fun isStaleContentEvent(
        eventPkg: String,
        nowUptimeMs: Long,
        foregroundIsExcluded: Boolean = false
    ): Boolean {
        if (eventPkg.isEmpty()) return true
        if (foregroundIsExcluded) return false
        val knownFg = foregroundPackage.ifEmpty { recentPackage(nowUptimeMs) }
        return knownFg.isNotEmpty() && knownFg != eventPkg
    }

    /**
     * Commits the currently inspected foreground (windowId, pkg).
     * Returns true when either the foreground package OR valid window identity changed.
     */
    fun enter(windowId: Int, pkg: String): Boolean {
        val sameWindow = (windowId < 0 || foregroundWindow == windowId)
        if (sameWindow && foregroundPackage == pkg) return false
        if (windowId >= 0) foregroundWindow = windowId
        foregroundPackage = pkg
        return true
    }

    fun currentForegroundPackage(): String = foregroundPackage

    fun isForeground(windowId: Int): Boolean = foregroundWindow >= 0 && foregroundWindow == windowId

    /** Enforces a minimum 2-second cooldown between GLOBAL_ACTION_BACK dispatches. */
    fun requestBack(nowElapsedMs: Long): Boolean {
        if (nowElapsedMs < nextBackAt) return false
        nextBackAt = nowElapsedMs + BACK_COOLDOWN_MS
        return true
    }

    /** Prevents duplicate Focus/Home redirects within a single transition animation. */
    fun requestRedirect(nowElapsedMs: Long): Boolean {
        if (nowElapsedMs < nextRedirectAt) return false
        nextRedirectAt = nowElapsedMs + REDIRECT_DEBOUNCE_MS
        return true
    }

    fun clear() {
        packages.clear()
        latestWindow = -1
        latestWindowAt = 0L
        latestStatePackage = ""
        latestStateAt = 0L
        foregroundWindow = -1
        foregroundPackage = ""
    }

    companion object {
        private const val MAX_CACHED_WINDOWS = 24
        private const val RECENT_EVENT_WINDOW_MS = 2000L
        private const val BACK_COOLDOWN_MS = 2000L
        private const val REDIRECT_DEBOUNCE_MS = 1000L
    }
}
