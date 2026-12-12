package cn.norlive.focus

import cn.norlive.focus.data.*
import org.junit.Assert.*
import org.junit.Test

class BackupCodecTest {
    @Test fun liveTimerBackupAndDefault() {
        val input=AppState(settings=TimerSettings(liveTimer=false))
        assertFalse(BackupCodec.decode(BackupCodec.encode(input).toString())!!.settings.liveTimer)
        assertTrue(BackupCodec.decode("""{"settings":{}}""")!!.settings.liveTimer)
    }
    @Test fun themePersistsInRoomAndBackup() {
        val state = AppState(settings=TimerSettings(themeHex="1A53E2",chartPalette=2))
        for(full in listOf(false,true)) {
            val raw=BackupCodec.encode(state,full).toString()
            assertEquals(state.settings,BackupCodec.decode(raw)!!.settings)
        }
    }
    @Test fun oldOrInvalidColorGetsDefault() {
        val raw="""{"settings":{"themeHex":"x","chartPalette":9,"goalMinutes":95}}"""
        val decoded=BackupCodec.decode(raw)!!.settings
        assertEquals(DEFAULT_THEME,decoded.themeHex)
        assertEquals(0,decoded.chartPalette)
        assertEquals(95,decoded.goalMinutes)
    }
    @Test fun versionTwoReadsSeparateHistory() {
        val json = """{"schema":2,"settings":{"focusMinutes":35},"tasks":[{"id":"a","name":"A"}]}"""
        val history = """[{"taskId":"a","taskName":"A","startMillis":1000,"endMillis":61000,"durationSeconds":60}]"""
        val state = BackupCodec.decode(json,history)!!
        assertEquals("a",state.records.single().taskId)
        assertEquals("未分类",state.tasks.single().category)
        assertEquals(35,state.settings.focusMinutes)
        assertEquals("off",state.settings.ambient)
        assertFalse(state.records.single().stopwatch)
    }

    @Test fun stopwatchRoundTrip() {
        val up = TimerSnapshot(TimerMode.STOPWATCH,0,0,startedAtMillis=1000,runningSince=1000,
            activeTaskId="a",activeCategory="学习").pausedAt(8000).copy(runningSince=9000)
        val state = AppState(timer=up, tasks=listOf(FocusTask("a","A",category="学习")),
            records=listOf(up.finishStopwatch(11000)!!),
            settings=TimerSettings(goalMinutes=70,ambient="brown",cueVolume=55,focusTone=2,keepAwake=false))
        assertEquals(state,BackupCodec.decode(BackupCodec.encode(state).toString()))
    }
}
