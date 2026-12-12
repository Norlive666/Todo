package cn.norlive.focus.timer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Icon
import cn.norlive.focus.R
import cn.norlive.focus.data.TimerSnapshot

/** One cached frame per output. SystemUI may use only alpha for the Android small icon. */
internal class TimerIcon(private val context: Context) {
    private data class Frame(val work: Boolean, val percent: Int, val color: Boolean)
    private val frames = arrayOfNulls<Pair<Frame, Icon>>(2)

    fun icon(timer: TimerSnapshot, now: Long, color: Boolean): Icon {
        val frame = Frame(timer.mode.isWork, IslandContent.progress(timer, now), color)
        val index = if (color) 1 else 0
        frames[index]?.let { if (it.first == frame) return it.second }
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val inset = if (timer.isStopwatch) 5 else 21
        if (!timer.isStopwatch) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeWidth = 8f
                this.color = 0x40FFFFFF
            }
            canvas.drawCircle(48f, 48f, 43f, paint)
            paint.color = when {
                !color -> Color.WHITE
                frame.work -> Color.rgb(75, 243, 202)
                else -> Color.rgb(255, 199, 66)
            }
            if (frame.percent > 0) {
                canvas.drawArc(5f, 5f, 91f, 91f, -90f, frame.percent * 3.6f, false, paint)
            }
        }
        val res = if (frame.work) R.drawable.ic_timer_focus else R.drawable.ic_timer_break
        requireNotNull(context.getDrawable(res)).apply {
            setBounds(inset, inset, 96 - inset, 96 - inset)
            draw(canvas)
        }
        return Icon.createWithBitmap(bitmap).also { frames[index] = frame to it }
    }
}
