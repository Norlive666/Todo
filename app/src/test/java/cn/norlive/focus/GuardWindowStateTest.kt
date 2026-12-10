package cn.norlive.focus

import cn.norlive.focus.guard.GuardWindowState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardWindowStateTest {
    @Test
    fun repeatedExitAndReEntryResetsForegroundEvenWithReusedWindowId() {
        val windows = GuardWindowState()
        val bili = "tv.danmaku.bili"
        val home = "com.miui.home"

        assertFalse(windows.observeState(31, bili, 100))
        assertEquals(bili, windows.packageFor(31))
        assertTrue(windows.enter(31, bili))
        assertFalse(windows.enter(31, bili))

        // Exiting to launcher signals a package transition immediately.
        assertTrue(windows.observeState(4, home, 300))
        assertEquals(home, windows.packageFor(4))
        assertTrue(windows.enter(4, home))

        // Re-entering Bilibili with the same window ID still triggers enter() = true.
        assertTrue(windows.observeState(31, bili, 900))
        assertTrue(windows.enter(31, bili))
    }

    @Test
    fun pruneToClearsStaleClosedWindows() {
        val windows = GuardWindowState()
        windows.observeState(31, "tv.danmaku.bili", 100)
        windows.observeState(4, "com.miui.home", 200)
        windows.pruneTo(setOf(4))

        assertEquals("", windows.packageFor(31))
        assertEquals("com.miui.home", windows.packageFor(4))
    }

    @Test
    fun staleBackgroundContentEventsAreIgnoredUnlessForegroundIsExcluded() {
        val windows = GuardWindowState()
        windows.observeState(31, "tv.danmaku.bili", 1000)
        windows.enter(31, "tv.danmaku.bili")

        assertFalse(windows.isStaleContentEvent("tv.danmaku.bili", 1200, foregroundIsExcluded = false))
        assertTrue(windows.isStaleContentEvent("com.tencent.mm", 1200, foregroundIsExcluded = false))

        // After returning to Launcher (excluded), warm-resuming a supervised app must NOT be treated as stale.
        windows.observeState(4, "com.miui.home", 1500)
        windows.enter(4, "com.miui.home")
        assertFalse(windows.isStaleContentEvent("tv.danmaku.bili", 1800, foregroundIsExcluded = true))
    }

    @Test
    fun backCooldownSurvivesTransientUnknownWindows() {
        val windows = GuardWindowState()
        val bili = "tv.danmaku.bili"

        assertTrue(windows.requestBack(100))
        windows.enter(31, bili)
        windows.enter(32, "")
        windows.remove(31)
        windows.enter(33, bili)

        assertFalse(windows.requestBack(550))
        assertFalse(windows.requestBack(2099))
        assertTrue(windows.requestBack(2100))

        assertTrue(windows.requestRedirect(100))
        assertFalse(windows.requestRedirect(500))
        assertTrue(windows.requestRedirect(1100))
    }
}
