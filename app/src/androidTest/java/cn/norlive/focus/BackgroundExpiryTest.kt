package cn.norlive.focus

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.TimerMode
import cn.norlive.focus.timer.TimerAlarmReceiver
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Run on a clean emulator. No Activity and no foreground ticker are launched.
 * Only the scheduled broadcast can complete the session during the wait.
 */
@RunWith(AndroidJUnit4::class)
class BackgroundExpiryTest {
    @Test fun alarmPersistsExactlyOnceWithNoActivity() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue("Requires a clean test installation", !ctx.getDatabasePath("focus-3.db").exists())
        assumeTrue(TimerAlarmReceiver.canScheduleExact(ctx))
        FocusStore.init(ctx)
        val before = FocusStore.state.value
        assumeTrue(before.records.isEmpty() && !before.timer.isStarted)
        FocusStore.updateSettings(ctx) {
            it.copy(focusMinutes = 1, autoAdvance = false, countdownNotification = false,
                finishedVibration = true, finishedSound = false, finishedNotification = false, ambient = "off")
        }
        FocusStore.switchMode(ctx, TimerMode.FOCUS)
        FocusStore.startTimer(ctx)
        val end = FocusStore.state.value.timer.endTimeMillis
        assertTrue(end > System.currentTimeMillis())
        Thread.sleep(66_000L)
        val after = FocusStore.state.value
        assertFalse("Alarm did not finish in the background", after.timer.isRunning)
        assertEquals(TimerMode.SHORT_BREAK, after.timer.mode)
        assertEquals(1, after.records.size)
        assertEquals(end, after.records.single().endMillis)
        assertEquals(60, after.records.single().durationSeconds)
        assertFalse(FocusStore.completeTimerIfDue(ctx, end))
        assertEquals(1, FocusStore.state.value.records.size)
    }
}
