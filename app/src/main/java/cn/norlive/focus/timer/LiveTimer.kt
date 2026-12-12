package cn.norlive.focus.timer

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import cn.norlive.focus.R
import cn.norlive.focus.data.AppState
import org.json.JSONObject

/** One ongoing notification, independently consumable by SystemUI and HyperOS. */
internal object LiveTimer {
    // Public framework extras used literally so this also builds with compileSdk 35.
    private const val REQUEST = "android.requestPromotedOngoing"
    private const val CRITICAL = "android.shortCriticalText"
    private const val PROMOTED = 0x00040000
    private const val PROTOCOL = "notification_focus_protocol"
    private const val MI_PARAM = "miui.focus.param"
    private val miDevice = listOf(Build.MANUFACTURER,Build.BRAND).any {
        it.equals("xiaomi",true) || it.equals("redmi",true) || it.equals("poco",true)
    }
    val androidLive get() = Build.VERSION.SDK_INT >= 36
    val available get() = miDevice || androidLive

    private fun protocol(ctx: Context) = runCatching {
        Settings.System.getInt(ctx.contentResolver,PROTOCOL,0)
    }.getOrDefault(0)

    // Some releases do not expose the version. In that case let SystemUI interpret
    // the optional data. OS1/2 must not be sent an OS3-only template.
    fun tryIsland(ctx: Context) = miDevice && protocol(ctx) !in 1..2

    fun attach(ctx: Context, note: Notification, state: AppState, now: Long,
               interactive: Boolean, xiaomi: Boolean, label: String, detail: String,
               offText: String, pause: PendingIntent) {
        if (!IslandContent.enabled(state,now)) return
        val t=state.timer
        if (androidLive) {
            note.extras.putBoolean(REQUEST,true)
            // For a stopwatch the platform can advance the positive chronometer itself.
            if (!t.isStopwatch && interactive) note.extras.putString(CRITICAL,IslandContent.clock(t,now))
        }
        if (!xiaomi) return
        try {
            val payload=JSONObject(IslandContent.payload(t,now,interactive,label,detail,offText)).toString()
            if (payload.toByteArray(Charsets.UTF_8).size > 3072) return
            val image=Icon.createWithResource(ctx,R.drawable.ic_focus_island)
            val action=Notification.Action.Builder(Icon.createWithResource(ctx,R.drawable.ic_island_pause),
                "暂停",pause).build()
            val extension=Bundle().apply {
                putBundle("miui.focus.pics",Bundle().apply { putParcelable(IslandContent.PIC,image) })
                putBundle("miui.focus.actions",Bundle().apply { putParcelable(IslandContent.PAUSE,action) })
                putString(MI_PARAM,payload)
            }
            note.extras.putAll(extension)
        } catch (e: RuntimeException) {
            Log.w("FocusIsland","Could not attach HyperOS data",e)
        }
    }

    /** Run on Dispatchers.IO only. All checks refer to this installation, not other apps. */
    fun report(ctx: Context): String {
        val nm=ctx.getSystemService(NotificationManager::class.java) ?: return "未找到系统通知服务"
        val channel=nm.getNotificationChannel(TimerAlertHelper.CHANNEL_SESSION)
        val messages=mutableListOf<String>()
        if (!nm.areNotificationsEnabled()) messages.add("系统通知已关闭，请先允许通知。")
        if (channel?.importance==NotificationManager.IMPORTANCE_NONE) messages.add("番茄钟倒计时渠道已关闭。")
        if (channel?.importance==NotificationManager.IMPORTANCE_MIN) messages.add("当前渠道重要性过低，无法使用 Android 实时通知。")
        if (miDevice) {
            val version=protocol(ctx)
            val allowed=runCatching {
                val args=Bundle().apply { putString("package",ctx.packageName) }
                ctx.contentResolver.call(Uri.parse("content://miui.statusbar.notification.public"),
                    "canShowFocus",null,args)?.takeIf { it.containsKey("canShowFocus") }?.getBoolean("canShowFocus")
            }.getOrNull()
            messages.add(when(version) {
                0 -> "小米系统未返回焦点通知协议版本。"
                1,2 -> "焦点通知协议 v$version，低于超级岛所需版本。"
                else -> "小米焦点通知协议 v$version"
            })
            messages.add(when(allowed) {
                true -> "小米焦点通知已获允许。"
                false -> "焦点通知未获允许。请检查系统开关，若无入口，应用可能尚未获小米开通。"
                null -> "系统未返回焦点通知授权状态。"
            })
        }
        if (androidLive) {
            val granted=runCatching {
                NotificationManager::class.java.getMethod("canPostPromotedNotifications").invoke(nm) as? Boolean
            }.getOrNull()
            messages.add("Android 实时通知 · "+when(granted) {
                true -> "已允许"
                false -> "未允许"
                null -> "系统未返回状态"
            })
        }
        val note=runCatching { nm.activeNotifications.firstOrNull {
            it.id==TimerAlertHelper.NOTIF_ID_SESSION && it.tag==null
        }?.notification }.getOrNull()
        if(note!=null) {
            if(note.extras.containsKey(MI_PARAM)) messages.add("当前通知已附带超级岛数据。")
            if(androidLive && (note.flags and PROMOTED)!=0) messages.add("系统已将当前计时设为实时通知。")
        }
        return messages.joinToString("\n")
    }

    fun openPromotion(ctx: Context) {
        try {
            ctx.startActivity(Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS")
                .putExtra(Settings.EXTRA_APP_PACKAGE,ctx.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: RuntimeException) {
            TimerAlertHelper.openNotificationSettings(ctx)
        }
    }
}
