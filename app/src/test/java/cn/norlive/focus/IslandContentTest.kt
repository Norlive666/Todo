package cn.norlive.focus

import cn.norlive.focus.data.*
import cn.norlive.focus.timer.IslandContent
import org.junit.Assert.*
import org.junit.Test

class IslandContentTest {
    private val timer=TimerSnapshot(endTimeMillis=1501000L,startedAtMillis=1000L)
    private val state=AppState(timer=timer)
    private fun Map<*,*>.child(key: String) = this[key] as Map<*,*>
    private fun params(t: TimerSnapshot=timer,on: Boolean=true, name: String="概率论"): Map<*,*> =
        IslandContent.payload(t,1000,on,t.mode.label,name,"15:30 结束").child("param_v2")

    @Test fun noIslandAfterExpiryOrPause() {
        assertTrue(IslandContent.enabled(state,1500999L))
        assertFalse(IslandContent.enabled(state,1501000L))
        assertFalse(IslandContent.enabled(state,1512000L))
        assertEquals("00:00",IslandContent.clock(timer,1512000L))
        assertFalse(IslandContent.enabled(state.copy(timer=timer.pausedAt(1300L)),1600L))
    }
    @Test fun userChoiceEvenWhenAmbienceForcesForeground() {
        assertFalse(IslandContent.enabled(state.copy(settings=TimerSettings(liveTimer=false)),1000L))
        val audio=state.copy(settings=TimerSettings(ambient="waves",countdownNotification=false))
        assertTrue(audio.useForegroundTimer())
        assertFalse(IslandContent.enabled(audio,1000L))
    }
    @Test fun workAndBreakChipsAndAction() {
        for (mode in listOf(TimerMode.FOCUS,TimerMode.SHORT_BREAK,TimerMode.LONG_BREAK)) {
            val root=params(timer.copy(mode=mode))
            val island=root.child("param_island")
            assertEquals(false,root["filterWhenNoPermission"])
            assertEquals(false,root["enableFloat"])
            assertEquals(1500,island["islandTimeout"])
            assertEquals(IslandContent.PIC,island.child("smallIslandArea").child("picInfo")["pic"])
            val big=island.child("bigIslandArea")
            assertEquals("25:00",big.child("textInfo")["title"])
            assertEquals(IslandContent.PIC,big.child("imageTextInfoLeft").child("picInfo")["pic"])
            val controls = (root["actions"] as List<*>).map { it as Map<*,*> }
            assertEquals(if (mode.isWork) IslandContent.PAUSE else IslandContent.SKIP,controls.first()["action"])
            assertEquals(IslandContent.EXTEND,controls.last()["action"])
            assertEquals(if (mode.isWork) "+5 分钟" else "+1 分钟",controls.last()["actionTitle"])
            assertEquals("25:00",root.child("hintInfo")["title"])
            assertEquals("概率论",root.child("baseInfo")["title"])
        }
    }
    @Test fun sleepDoesNotFreezeCountdownInChip() {
        val root=params(on=false)
        assertTrue(root.child("hintInfo")["title"].toString().contains("15:30 结束"))
        assertEquals("计时中",root.child("param_island").child("bigIslandArea").child("textInfo")["title"])
    }
    @Test fun shortClockAndStopwatchResume() {
        assertEquals("00:01",IslandContent.clock(timer,1500999L))
        assertEquals("3h00",IslandContent.clock(timer.copy(endTimeMillis=10801000L),1000L))
        val up=TimerSnapshot(mode=TimerMode.STOPWATCH,startedAtMillis=1000L,runningSince=20000L,
            spans=listOf(FocusSpan(1000L,11000L)))
        assertTrue(IslandContent.enabled(state.copy(timer=up),25000L))
        assertEquals("00:15",IslandContent.clock(up,25000L))
        assertFalse(IslandContent.enabled(state.copy(timer=up.pausedAt(25000L)),26000L))
    }
    @Test fun userTextStaysOutOfStatusBar() {
        val root=params(name="读书\n"+"🍅".repeat(80))
        val text=root.child("baseInfo")["title"].toString()
        assertFalse(text.contains('\n'))
        assertEquals(24,text.codePointCount(0,text.length))
        assertTrue(text.endsWith("…"))
        assertFalse(root.child("param_island").toString().contains("读书"))
    }

    @Test fun ringTracksRemainingTimeAndExtension() {
        assertEquals(100, IslandContent.progress(timer, 1000))
        assertEquals(50, IslandContent.progress(timer, 751000))
        assertEquals(1, IslandContent.progress(timer, 1500999))
        assertEquals(0, IslandContent.progress(timer, 1501000))
        val next = requireNotNull(timer.extendedAt(751000))
        assertEquals(1800, next.totalSeconds)
        assertEquals(1050, next.displaySeconds(751000))
        assertEquals(59, IslandContent.progress(next, 751000))
        assertNotEquals(timer.notificationKey, next.notificationKey)
        assertFalse(next.due(1801000, timer.endTimeMillis))
        assertTrue(next.due(1801000, next.endTimeMillis))
        assertEquals(listOf(FocusSpan(1000,1801000)), next.activeThrough(1801000))
        assertNull(timer.extendedAt(1501000))
        assertNull(timer.pausedAt(501000).extendedAt(551000))
    }

    @Test fun extensionPreservesSubsecondPauseHistoryAndLimits() {
        val paused = timer.pausedAt(500125)
        val resumed = paused.copy(endTimeMillis = 600000 + paused.segmentMillis)
        val next = requireNotNull(resumed.extendedAt(601000))
        val spans = next.activeThrough(next.endTimeMillis)
        assertEquals(1800000L, spans.sumOf { it.end - it.start })
        assertEquals(FocusSpan(1000,500125),spans.first())
        assertEquals(600000L,spans.last().start)
        for (mode in listOf(TimerMode.SHORT_BREAK, TimerMode.LONG_BREAK)) {
            val rest = timer.copy(mode=mode)
            assertEquals(1561000L, rest.extendedAt(2000)?.endTimeMillis)
        }
        val full = timer.copy(totalSeconds=10800)
        assertNull(full.extendedAt(1001))
        assertEquals(1, IslandContent.controls(full).size)
        val up = TimerSnapshot(mode=TimerMode.STOPWATCH,runningSince=1000)
        assertNull(up.extendedAt(1001))
        assertEquals(IslandContent.PAUSE,IslandContent.controls(up).single().key)
    }
}
