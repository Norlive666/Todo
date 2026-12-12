package cn.norlive.focus.timer

import cn.norlive.focus.data.*
import java.util.Locale

/** Pure representation of one update. Never publish an expired or paused session. */
internal object IslandContent {
    const val PIC = "miui.focus.pic_tomatoes"
    const val PAUSE = "miui.focus.action_pause"

    fun enabled(state: AppState, now: Long): Boolean = state.settings.liveTimer &&
        state.settings.countdownNotification && state.timer.isRunning &&
        (state.timer.isStopwatch || state.timer.endTimeMillis > now)

    fun clock(t: TimerSnapshot, now: Long): String {
        val seconds = t.displaySeconds(now)
        return when {
            seconds < 6000 -> String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
            seconds < 360000 -> String.format(Locale.ROOT, "%dh%02d", seconds / 3600, seconds / 60 % 60)
            else -> "${seconds/3600}h"
        }
    }

    // Keep user text in a value, never interpolate it into JSON source. Bound the payload
    // even if the title was imported, and don't split a Unicode surrogate pair.
    private fun singleLine(value: String): String {
        val text = value.take(100).map { if (it.isISOControl()) ' ' else it }.joinToString("").trim()
        return if (text.codePointCount(0, text.length) > 24)
            text.substring(0, text.offsetByCodePoints(0, 23)) + "…" else text
    }

    fun payload(t: TimerSnapshot, now: Long, interactive: Boolean, label: String, detail: String,
                screenOffText: String): Map<String,Any> {
        val time = if (interactive) clock(t,now) else "计时中"
        val title = if (interactive) "$label · $time" else if (t.isStopwatch) label else "$label · $screenOffText"
        val pic = mapOf("type" to 1, "pic" to PIC)
        val island = mapOf(
            "islandProperty" to 1, "islandOrder" to false,
            "islandTimeout" to if (t.isStopwatch) 43200 else Deadline.seconds(t.endTimeMillis,now).coerceIn(1,10800),
            "bigIslandArea" to mapOf(
                "imageTextInfoLeft" to mapOf("type" to 1,"picInfo" to pic),
                "textInfo" to mapOf("title" to time)
            ),
            "smallIslandArea" to mapOf("picInfo" to pic)
        )
        return mapOf("param_v2" to mapOf(
            "protocol" to 1, "business" to "focus_timer", "updatable" to true,
            "reopen" to "reopen", "filterWhenNoPermission" to false,
            "islandFirstFloat" to false, "enableFloat" to false,
            "ticker" to label, "tickerPic" to PIC, "param_island" to island,
            "baseInfo" to mapOf("type" to 2, "title" to title, "content" to singleLine(detail)),
            "hintInfo" to mapOf("type" to 1, "title" to "暂停", "actionInfo" to mapOf("action" to PAUSE))
        ))
    }
}
