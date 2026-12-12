package cn.norlive.focus

import cn.norlive.focus.data.FocusRecord
import cn.norlive.focus.data.FocusStore
import cn.norlive.focus.data.TimerMode
import cn.norlive.focus.data.TimerSettings
import cn.norlive.focus.data.TimerSnapshot
import cn.norlive.focus.timer.FocusSessionService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerModelsTest {
    @Test
    fun durationSecondsClampsBounds() {
        val settings = TimerSettings(focusMinutes = 0, shortBreakMinutes = 99, longBreakMinutes = 200)
        assertEquals(60, settings.durationSeconds(TimerMode.FOCUS))
        assertEquals(60 * 60, settings.durationSeconds(TimerMode.SHORT_BREAK))
        assertEquals(120 * 60, settings.durationSeconds(TimerMode.LONG_BREAK))
    }

    @Test
    fun independentFocusAndBreakAlertSettings() {
        val s = TimerSettings(
            finishedVibration = true,
            finishedSound = false,
            breakFinishedVibration = false,
            breakFinishedSound = true
        )
        assertTrue(s.finishedVibration)
        assertFalse(s.finishedSound)
        assertFalse(s.breakFinishedVibration)
        assertTrue(s.breakFinishedSound)
    }

    @Test
    fun liveRemainingSecondsCountsDownAndNeverGoesNegative() {
        val snap = TimerSnapshot(
            mode = TimerMode.FOCUS,
            remainingSeconds = 1500,
            totalSeconds = 1500,
            endTimeMillis = 10_000L,
            startedAtMillis = 1_000L
        )
        assertEquals(5, snap.liveRemainingSeconds(5_500L))
        assertEquals(1, snap.liveRemainingSeconds(9_999L))
        assertEquals(0, snap.liveRemainingSeconds(10_000L))
        assertEquals(0, snap.liveRemainingSeconds(15_000L))
    }

    @Test
    fun formatClockFormatsMinutesAndSeconds() {
        assertEquals("25:00", FocusSessionService.formatClock(1500))
        assertEquals("00:05", FocusSessionService.formatClock(5))
        assertEquals("00:00", FocusSessionService.formatClock(-10))
    }

    @Test
    fun csvExportAndImportRoundTripHandlesQuotesAndFormulaGuard() {
        val original = listOf(
            FocusRecord(
                taskId = "1",
                taskName = "=SUM(A1)",
                startMillis = 1_700_000_000_000L,
                endMillis = 1_700_001_500_000L,
                durationSeconds = 1500
            ),
            FocusRecord(
                taskId = "2",
                taskName = "概率论, \"第一章\"",
                startMillis = 1_700_002_000_000L,
                endMillis = 1_700_003_500_000L,
                durationSeconds = 1500
            )
        )
        val csv = FocusStore.buildFocusCsv(original)
        assertTrue(csv.contains("\"'=SUM(A1)\""))
        assertTrue(csv.contains("1500,25.00"))

        val imported = FocusStore.parseFocusCsv(csv)
        assertEquals(2, imported.size)
        assertEquals("=SUM(A1)", imported[0].taskName)
        assertEquals(1500, imported[0].durationSeconds)
        assertEquals("概率论, \"第一章\"", imported[1].taskName)
        assertEquals(original[0].startMillis / 1000L, imported[0].startMillis / 1000L)
        assertEquals(original[1].endMillis / 1000L, imported[1].endMillis / 1000L)
    }
}
