package dev.tenshell.clock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.format.DateFormat
import dev.tenshell.ui.Look
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** BlackBerry 10's clock face: a ring between a circle and a square, 432 px wide, around x 360. */
object Dial {
    class Tint(val rail: Int, val hours: Int, val minutes: Int, val words: Int, val hour: Int, val hourFoot: Int, val minute: Int, val minuteFoot: Int, val second: Int, val day: Boolean = false)
    const val INK = 0xFF7F2205.toInt()
    val NORMAL = Tint(0xFF353535.toInt(), Color.WHITE, 0xFF5B5B5B.toInt(), Color.WHITE, Color.WHITE, Color.WHITE, Color.WHITE, Color.WHITE, Look.ACCENT, day = true)
    val NIGHT = Tint(0xFF1F1F1F.toInt(), INK, INK, INK, 0xFFFF5400.toInt(), 0xFF282828.toInt(), 0xFFFF3C00.toInt(), 0xFF353535.toInt(), 0xFF282828.toInt())
    val DAY = 0xFF646464.toInt().let { Tint(0xFFF5F5F5.toInt(), 0xFFFF3333.toInt(), 0xFF969696.toInt(), it, it, it, it, it, 0xFF0092CC.toInt()) }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val number = Look.text(50f, Look.semibold, 0, Paint.Align.CENTER); private val half = Look.text(26f, Look.regular, 0, Paint.Align.CENTER); private val date = Look.text(19f, Look.regular, 0xFFD3D3D3.toInt(), Paint.Align.CENTER)
    private val slot = Path(); private val ring = Path()

    /** A point on a ring of size [a] around [mid], with 0 degrees at twelve o'clock. */
    fun at(a: Float, deg: Float, mid: Float, then: (Float, Float) -> Unit) {
        val t = deg * PI / 180; val r = a / (abs(sin(t)).pow(4.0) + abs(cos(t)).pow(4.0)).pow(.25)
        then(360f + (r * sin(t)).toFloat(), mid - (r * cos(t)).toFloat())
    }
    /** AM or PM, or nothing on a 24 hour clock. */
    fun half(c: Context) = if (DateFormat.is24HourFormat(c)) "" else if (Calendar.getInstance()[Calendar.HOUR_OF_DAY] < 12) "AM" else "PM"
    /** A time of day, from minutes after midnight. */
    fun time(c: Context, m: Int): String = if (DateFormat.is24HourFormat(c)) "%02d:%02d".format(m / 60, m % 60) else "${(m / 60 + 11) % 12 + 1}:%02d ${if (m < 720) "AM" else "PM"}".format(m % 60)

    fun draw(c: Canvas, t: Tint, mid: Float, half: String, alpha: Float = 1f, rail: Float = 1f) {
        val layer = if (alpha < 1f) c.saveLayerAlpha(0f, mid - 360f, 720f, mid + 480f, (alpha * 255).toInt()) else -1
        if (rail > 0f) {
            line.color = t.rail; line.alpha = (rail * 255).toInt(); line.strokeWidth = 12f
            ring.rewind(); for (a in 0..360 step 2) at(210f, a.toFloat(), mid) { x, y -> if (a == 0) ring.moveTo(x, y) else ring.lineTo(x, y) }; ring.close(); c.drawPath(ring, line)
        }
        for (m in 0 until 60) if (m % 15 !in setOf(0, 1, 14)) at(196f, m * 6f, mid) { x0, y0 -> at(if (m % 5 == 0) 172f else 186f, m * 6f, mid) { x1, y1 -> line.color = if (m % 5 == 0) t.hours else t.minutes; line.strokeWidth = if (m % 5 == 0) 6f else 2.5f; c.drawLine(x0, y0, x1, y1, line) } }
        number.color = t.words; c.drawText("12", 361f, mid - 155f, number); c.drawText("6", 360f, mid + 192f, number); c.drawText("3", 540f, mid + 18f, number); c.drawText("9", 181f, mid + 18f, number)
        val now = Calendar.getInstance(); val h = now[Calendar.HOUR_OF_DAY]; val m = now[Calendar.MINUTE]; val s = now[Calendar.SECOND]
        this.half.color = if (t.day) Look.fade(t.words, .3f) else t.words; c.drawText(half, 360f, mid - 91f, this.half)
        if (t.day) { fill.color = 0xFF1A1A1A.toInt(); c.drawRect(318f, mid + 75f, 402f, mid + 105f, fill); c.drawText(now.getDisplayName(Calendar.DAY_OF_WEEK, Calendar.SHORT, Locale.getDefault()).orEmpty().uppercase() + " " + now[Calendar.DAY_OF_MONTH], 360f, mid + 97f, date) }
        c.save(); c.rotate(h % 12 * 30f + m / 2f, 360f, mid)
        // The hour hand has an open slot, 3 wide, in its tip.
        slot.reset(); slot.fillType = Path.FillType.EVEN_ODD; slot.addRoundRect(356f, mid - 104.5f, 364f, mid - 33f, floatArrayOf(4f, 4f, 4f, 4f, 0f, 0f, 0f, 0f), Path.Direction.CW); slot.addRect(358.5f, mid - 101.5f, 361.5f, mid - 84.5f, Path.Direction.CW)
        fill.color = t.hour; c.drawPath(slot, fill); fill.color = t.hourFoot; c.drawRect(356f, mid - 33f, 364f, mid, fill); c.drawCircle(360f, mid, 12.5f, fill); c.restore()
        c.save(); c.rotate(m * 6f + s / 10f, 360f, mid)
        fill.color = t.minute; c.drawRoundRect(358f, mid - 153.5f, 362f, mid - 43.5f, 2f, 2f, fill); fill.color = t.minuteFoot; c.drawRect(358f, mid - 43.5f, 362f, mid, fill); c.drawCircle(360f, mid, 12.5f, fill); c.restore()
        c.save(); c.rotate(s * 6f, 360f, mid); fill.color = t.second; c.drawRect(359f, mid - 193.5f, 361f, mid + 32.5f, fill); c.drawCircle(360f, mid, 6.5f, fill); c.restore()
        if (layer >= 0) c.restoreToCount(layer)
    }
}
