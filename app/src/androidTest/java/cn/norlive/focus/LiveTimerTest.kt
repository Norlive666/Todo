package cn.norlive.focus

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cn.norlive.focus.data.*
import cn.norlive.focus.timer.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** Verify actual Android Bundle / Icon / Action serialization without posting anything. */
@RunWith(AndroidJUnit4::class)
class LiveTimerTest {
    @Test fun standardAndXiaomiShareTheSameNotification() {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val now=System.currentTimeMillis()
        val state=AppState(timer=TimerSnapshot(startedAtMillis=now,endTimeMillis=now+60000))
        val pause=PendingIntent.getBroadcast(ctx,9111,
            Intent(ctx, TimerAlarmReceiver::class.java).setAction(TimerAlarmReceiver.ACTION_PAUSE),
            PendingIntent.FLAG_IMMUTABLE)
        fun note()=Notification.Builder(ctx,TimerAlertHelper.CHANNEL_SESSION)
            .setSmallIcon(R.drawable.ic_focus_notif).setContentTitle("专注中").setOngoing(true).build()
        val n=note()
        val task="概率论 \"复习\""
        LiveTimer.attach(ctx,n,state,now,true,true,"专注中",task,"",pause)
        val raw=requireNotNull(n.extras.getString("miui.focus.param"))
        assertTrue(raw.toByteArray().size<=3072)
        val v2=JSONObject(raw).getJSONObject("param_v2")
        assertEquals(task,v2.getJSONObject("baseInfo").getString("content"))
        val big=v2.getJSONObject("param_island").getJSONObject("bigIslandArea")
        assertEquals("01:00",big.getJSONObject("textInfo").getString("title"))
        val pic=big.getJSONObject("imageTextInfoLeft").getJSONObject("picInfo").getString("pic")
        assertTrue(n.extras.getBundle("miui.focus.pics")!!.containsKey(pic))
        val action=v2.getJSONObject("hintInfo").getJSONObject("actionInfo").getString("action")
        assertTrue(n.extras.getBundle("miui.focus.actions")!!.containsKey(action))
        if(Build.VERSION.SDK_INT>=36) {
            assertTrue(n.extras.getBoolean("android.requestPromotedOngoing"))
            assertEquals("01:00",n.extras.getString("android.shortCriticalText"))
        }
        val ordinary=note()
        LiveTimer.attach(ctx,ordinary,state.copy(settings=TimerSettings(liveTimer=false)),
            now,true,true,"专注中",task,"",pause)
        assertFalse(ordinary.extras.containsKey("miui.focus.param"))
        assertFalse(ordinary.extras.getBoolean("android.requestPromotedOngoing"))
        pause.cancel()
    }
}
