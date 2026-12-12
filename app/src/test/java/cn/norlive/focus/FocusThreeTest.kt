package cn.norlive.focus

import cn.norlive.focus.data.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class FocusThreeTest {
    private val up = TimerSnapshot(TimerMode.STOPWATCH, 0, 0, startedAtMillis = 1000,
        runningSince = 1000, activeTaskId = "one", activeCategory = "课程")

    @Test fun stopwatchDoesNotExpire() {
        assertFalse(up.due(9999999999))
        assertTrue(up.isRunning)
        assertEquals(0,up.displaySeconds(999))
        assertNull(up.finishStopwatch(1300))
    }

    @Test fun savesOnlyActiveIntervals() {
        val paused = up.pausedAt(3500)
        assertEquals(2,paused.displaySeconds(9800))
        assertFalse(paused.isRunning)
        val later = paused.copy(runningSince=10000)
        val saved = later.finishStopwatch(12500)!!
        assertEquals(5,saved.durationSeconds)
        assertEquals(2,saved.spans.size)
        assertEquals("课程",saved.category)
        assertTrue(saved.stopwatch)
        assertEquals(0,taskCounts(listOf(saved)).size)
        assertEquals(3500L,paused.finishStopwatch(4000)!!.endMillis)
    }

    @Test fun ambientRunsOnlyDuringWork() {
        val state = AppState(timer=up, settings=TimerSettings(ambient="waves", countdownNotification=false))
        assertTrue(state.useForegroundTimer())
        assertTrue(state.needsAmbient())
        assertFalse(state.copy(timer=up.pausedAt(4000)).needsAmbient())
        assertFalse(state.copy(timer=TimerSnapshot(mode=TimerMode.SHORT_BREAK,endTimeMillis=5000)).needsAmbient())
    }

    @Test fun categoriesKeepSimilarNamesDistinct() {
        val a = FocusTask("1","读书",category="学习")
        val b = FocusTask("2","读书",category="休闲")
        assertEquals(2,mergeTasks(listOf(a),listOf(b)).tasks.size)
    }

    @Test fun twoDaysExcludePause() {
        val day = LocalDate.of(2026,12,12)
        val zone = ZoneId.of("Asia/Shanghai")
        val midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val r = FocusRecord(null,"复习",midnight-120000,midnight+60000,90,
            listOf(FocusSpan(midnight-120000,midnight-60000),FocusSpan(midnight+30000,midnight+60000)))
        val daily = dailySeconds(listOf(r),day.minusDays(1),day,zone)
        assertEquals(60,daily[day.minusDays(1)])
        assertEquals(30,daily[day])
        assertEquals(30,dailySeconds(listOf(r),day,day,zone)[day])
    }

    @Test fun daylightSavingAndLeapYear() {
        val day = LocalDate.of(2024,3,10)
        val zone = ZoneId.of("America/New_York")
        val start = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val stop = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val r = FocusRecord(null,"A",start,stop,23*3600)
        assertEquals(23*3600,dailySeconds(listOf(r),day.minusDays(364),day,zone)[day])
    }

    @Test fun newCsvCarriesModeAndCategory() {
        val saved = up.finishStopwatch(63000)!!.copy(category="学习,实验")
        val parsed = FocusStore.parseFocusCsv(FocusStore.buildFocusCsv(listOf(saved))).single()
        assertTrue(parsed.stopwatch)
        assertEquals(saved.category,parsed.category)
    }
}
