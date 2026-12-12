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
            assertEquals(IslandContent.PAUSE,root.child("hintInfo").child("actionInfo")["action"])
            assertEquals("概率论",root.child("baseInfo")["content"])
        }
    }
    @Test fun sleepDoesNotFreezeCountdownInChip() {
        val root=params(on=false)
        assertTrue(root.child("baseInfo")["title"].toString().contains("15:30 结束"))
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
        val text=root.child("baseInfo")["content"].toString()
        assertFalse(text.contains('\n'))
        assertEquals(24,text.codePointCount(0,text.length))
        assertTrue(text.endsWith("…"))
        assertFalse(root.child("param_island").toString().contains("读书"))
    }
}
