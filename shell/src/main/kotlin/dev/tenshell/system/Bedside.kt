package dev.tenshell.system

import android.animation.ValueAnimator
import android.app.AlarmManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.format.DateFormat
import android.view.View
import android.view.animation.DecelerateInterpolator
import dev.tenshell.ui.Look
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * BlackBerry's bedside clock, drawn down over the lock screen by its tab: dim numbers on black,
 * and after five seconds only the clock itself. A touch lights it, a finger going up puts it away.
 */
class Bedside(context: Context, private val stay: (on: Boolean, light: Float) -> Unit) : View(context) {
    /** Where the black ends: 0 is away, 720 all of it. */
    var edge = 0f
        set(v) { field = v; visibility = if (v > 0f || tab > -TAB) VISIBLE else GONE; invalidate() }
    /** The tab under the edge, how far it has come out of the top. */
    private var tab = -TAB
    val on get() = edge >= 720f
    private var move: ValueAnimator? = null
    private var lit = 1f; private var lighting: ValueAnimator? = null
    private val sleep = Runnable { light(0f); stay(true, .02f) }

    init { visibility = GONE }

    fun rest() { move?.cancel(); removeCallbacks(sleep); tab = -TAB; edge = 0f; stay(false, -1f) }

    /** With the finger, which holds the tab. */
    fun pull(y: Float) { move?.cancel(); tab = 0f; edge = (y - 112f).coerceIn(0f, 720f) }
    /** The finger goes up from the foot, the clock with it. */
    fun lift(by: Float) { move?.cancel(); edge = (720f - by).coerceIn(0f, 720f) }

    fun end(open: Boolean) {
        move?.cancel(); val from = edge
        move = ValueAnimator.ofFloat(from, if (open) 720f else 0f).apply {
            duration = 250; interpolator = DecelerateInterpolator(); addUpdateListener { edge = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { move = null; if (open) touched() else { removeCallbacks(sleep); stay(false, -1f); peek() } } })
            start()
        }
    }

    /** The tab stands at the top for a moment and goes back into it. */
    fun peek() {
        if (edge > 0f) return
        move?.cancel()
        move = ValueAnimator.ofFloat(0f, -TAB).apply { duration = 1050; interpolator = DecelerateInterpolator(1.3f); addUpdateListener { tab = it.animatedValue as Float; edge = 0f }; start() }
    }

    /** True if it only woke. */
    fun touched(): Boolean {
        val woke = lit < 1f; light(1f); stay(true, -1f); removeCallbacks(sleep); postDelayed(sleep, 5000); return woke
    }
    private fun light(to: Float) { lighting?.cancel(); lighting = ValueAnimator.ofFloat(lit, to).apply { duration = 200; addUpdateListener { lit = it.animatedValue as Float; invalidate() }; start() } }

    // ---- drawing

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val number = Look.text(50f, Look.semibold, INK, Paint.Align.CENTER)
    private val half = Look.text(26f, Look.regular, INK, Paint.Align.CENTER)
    private val row = Look.text(30f, Look.regular, INK, Paint.Align.CENTER)

    /** A point of the rail's rounded square, 0 at twelve. */
    private fun at(a: Float, deg: Float, then: (Float, Float) -> Unit) {
        val t = deg * PI / 180; val r = a / (abs(sin(t)).pow(4.0) + abs(cos(t)).pow(4.0)).pow(.25)
        then(360f + (r * sin(t)).toFloat(), 340f - (r * cos(t)).toFloat())
    }

    override fun onDraw(c: Canvas) {
        fill.color = Color.BLACK; c.drawRect(0f, 0f, 720f, edge, fill)
        if (edge < 720f) {
            val y = if (edge > 0f) edge else tab
            Look.icon(c, "cloud-moon-fill", 360f, y + 35f, 38f, 0xFF4D4D4D.toInt())
            line.color = 0xFF4D4D4D.toInt(); line.strokeWidth = 3f; line.strokeCap = Paint.Cap.BUTT
            val p = Path(); p.moveTo(349f, y + 62f); p.lineTo(360f, y + 72f); p.lineTo(371f, y + 62f); c.drawPath(p, line); line.strokeCap = Paint.Cap.ROUND
        }
        if (edge <= 0f) return
        c.save(); c.clipRect(0f, 0f, 720f, edge); c.translate(0f, edge - 720f)
        if (lit > 0f) {
            line.color = 0xFF1F1F1F.toInt(); line.alpha = (lit * 255).toInt(); line.strokeWidth = 12f
            val p = Path(); for (a in 0..360 step 2) at(210f, a.toFloat()) { x, y -> if (a == 0) p.moveTo(x, y) else p.lineTo(x, y) }; p.close(); c.drawPath(p, line)
        }
        line.strokeCap = Paint.Cap.BUTT; line.color = INK
        for (m in 0 until 60) if (m % 15 != 0) at(196f, m * 6f) { x0, y0 -> at(if (m % 5 == 0) 172f else 186f, m * 6f) { x1, y1 -> line.strokeWidth = if (m % 5 == 0) 5f else 2f; c.drawLine(x0, y0, x1, y1, line) } }
        line.strokeCap = Paint.Cap.ROUND
        for (n in intArrayOf(12, 3, 6, 9)) at(170f, n % 12 * 30f) { x, y -> c.drawText("$n", x, y + 18f, number) }
        val now = Calendar.getInstance(); val h = now[Calendar.HOUR_OF_DAY]; val m = now[Calendar.MINUTE]; val s = now[Calendar.SECOND]
        if (!DateFormat.is24HourFormat(context)) c.drawText(if (h < 12) "AM" else "PM", 360f, 249f, half)
        hand(c, h % 12 * 30f + m / 2f, 100f, 11f, 12.5f, 0xFF282828.toInt(), hollow = true)
        hand(c, m * 6f + s / 10f, 150f, 8f, 12.5f, 0xFF353535.toInt())
        hand(c, s * 6f, 193f, 2.5f, 6.5f, 0xFF282828.toInt(), tail = 20f)
        if (lit > 0f) context.getSystemService(AlarmManager::class.java).nextAlarmClock?.let {
            row.alpha = (lit * 255).toInt(); val (t, a) = Bar.clock(context, it.triggerTime); val x = 360f - row.measureText("$t $a".trim()) / 2 - 24f
            Look.icon(c, "alarm-fill", x, 634f, 32f, INK, lit); c.drawText("$t $a".trim(), 380f, 645f, row)
        }
        c.restore()
        if (edge >= 720f) postInvalidateDelayed(1000 - System.currentTimeMillis() % 1000)
    }

    private fun hand(c: Canvas, angle: Float, long: Float, wide: Float, knob: Float, color: Int, tail: Float = 0f, hollow: Boolean = false) {
        c.save(); c.rotate(angle, 360f, 340f); fill.color = color
        if (hollow) { line.color = color; line.strokeWidth = 2.5f; c.drawRoundRect(360f - wide / 2, 340f - long, 360f + wide / 2, 340f, wide / 2, wide / 2, line) } else c.drawRoundRect(360f - wide / 2, 340f - long, 360f + wide / 2, 340f + tail, wide / 2, wide / 2, fill)
        c.drawCircle(360f, 340f, knob, fill); c.restore()
    }

    private companion object { const val TAB = 76f; const val INK = 0xFF7F2205.toInt() }
}
