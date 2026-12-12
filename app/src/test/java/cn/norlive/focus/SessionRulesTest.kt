package cn.norlive.focus

import cn.norlive.focus.data.*
import org.junit.Assert.*
import org.junit.Test

class SessionRulesTest {
    @Test fun backgroundDeadlineRegression() = cn.norlive.focus.timer.DeadlineCases.runAll()
    private val timer = TimerSnapshot(startedAtMillis = 1000, endTimeMillis = 61000,
        remainingSeconds = 60, totalSeconds = 60)

    @Test fun deadlineHasNoEarlyWindow() {
        assertFalse(timer.due(60999))
        assertTrue(timer.due(61000, 61000))
        assertFalse(timer.due(62000, 59000))
        assertFalse(timer.pausedAt(6100).due(71000))
    }

    @Test fun pauseKeepsSubSecondPrecision() {
        val pause = timer.pausedAt(60600)
        assertEquals(400L, pause.segmentMillis)
        assertEquals(1, pause.remainingSeconds)
        assertFalse(pause.isRunning)
        assertEquals(listOf(FocusSpan(1000,60600)), pause.spans)
    }

    @Test fun pauseIsNotCountedAcrossDays() {
        val resumed = timer.pausedAt(11000).copy(endTimeMillis = 111000)
        val record = FocusRecord(null, "自由专注", 1000, 111000, 60, resumed.activeThrough(111000))
        assertEquals(10.0, record.secondsIn(0, 11000), 0.0001)
        assertEquals(0.0, record.secondsIn(11000, 61000), 0.0001)
        assertEquals(50.0, record.secondsIn(61000, 112000), 0.0001)
    }

    @Test fun midnightSplit() {
        val r = FocusRecord("id", "C", 0, 1500000, 1500)
        assertEquals(600.0, r.secondsIn(0,600000), 0.001)
        assertEquals(900.0, r.secondsIn(600000,86400000), 0.001)
    }

    @Test fun legacyDurationIsConserved() {
        val r = FocusRecord(null, "C", 0, 200000, 100)
        assertEquals(100.0, r.secondsIn(0,50000) + r.secondsIn(50000,200000), .001)
    }

    @Test fun notificationOptOutWorks() {
        val state = AppState(timer = timer)
        assertTrue(state.useForegroundTimer())
        assertFalse(state.copy(settings = TimerSettings(countdownNotification = false)).useForegroundTimer())
        assertFalse(state.copy(timer = timer.pausedAt(31000)).useForegroundTimer())
    }

    @Test fun matchingNameRemapsHistory() {
        val merge = mergeTasks(listOf(FocusTask("1","A")), listOf(FocusTask("2","A")))
        assertEquals("1", merge.idMap["2"])
        assertEquals(1, merge.tasks.size)
    }

    @Test fun duplicateNamesRemainDistinctAndReimportable() {
        val tasks = listOf(FocusTask("a","A"),FocusTask("b","A"))
        val merge = mergeTasks(emptyList(), tasks)
        assertEquals(tasks, merge.tasks)
        assertEquals(tasks, mergeTasks(merge.tasks,tasks).tasks)
        assertEquals("b", merge.idMap["b"])
    }
}
