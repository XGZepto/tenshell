package dev.tenshell.system

import android.animation.ValueAnimator
import android.app.AlarmManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.SystemClock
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
 * BlackBerry's bedside clock, pulled down over the lock screen. It shows dim numbers on black, and
 * after five seconds only the clock. A touch lights it and a swipe up closes it.
 */
class Bedside(context: Context, private val stay: (on: Boolean, light: Float) -> Unit) : View(context) {
    /** The bottom of the black area. 0 is closed and 720 covers the whole screen. */
    var edge = 0f
        set(v) { field = v; visibility = if (v > 0f || tab > -TAB) VISIBLE else GONE; invalidate() }
    /** The position of the pull tab at the top of the screen. */
    private var tab = -TAB
    val on get() = edge >= 720f
    private var move: ValueAnimator? = null
    private var lit = 1f; private var lighting: ValueAnimator? = null
    private val sleep = Runnable { light(0f); stay(true, .02f) }

    /** The item with trackpad focus while the clock is lit. */
    private enum class On { NONE, ROW, LIST }
    private var at = On.NONE; private var pressed = On.NONE
    /** Opens the alarm list of the Clock app. */
    var alarms: (() -> Unit)? = null

    // ---- Ringing alarm

    /** The name of the ringing alarm, or null. */
    var ringing: String? = null
        set(name) {
            if (field == name) return
            val begins = field == null; field = name
            if (name != null && begins) { since = SystemClock.uptimeMillis(); removeCallbacks(sleep); lighting?.cancel(); lit = 1f; stay(true, -1f) }
            else if (name == null) { since = 0L; touched() }
            invalidate()
        }
    private var since = 0L

    init { visibility = GONE }

    fun rest() { move?.cancel(); removeCallbacks(sleep); if (ringing != null) ringing = null; removeCallbacks(sleep); at = On.NONE; tab = -TAB; edge = 0f; stay(false, -1f) }

    /** Moves the clock with the finger that holds the tab. */
    fun pull(y: Float) { move?.cancel(); tab = 0f; edge = (y - 112f).coerceIn(0f, 720f) }
    /** Moves the clock up with a finger swiping from the bottom. */
    fun lift(by: Float) { move?.cancel(); edge = (720f - by).coerceIn(0f, 720f) }

    fun end(open: Boolean) {
        move?.cancel(); val from = edge
        move = ValueAnimator.ofFloat(from, if (open) 720f else 0f).apply {
            duration = 250; interpolator = DecelerateInterpolator(); addUpdateListener { edge = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { move = null; if (open) { ShellService.reminder?.look(); touched() } else { removeCallbacks(sleep); at = On.NONE; stay(false, -1f); peek(); ShellService.reminder?.look() } } })
            start()
        }
    }

    /** Shows the tab briefly at the top and hides it again. */
    fun peek() {
        if (edge > 0f) return
        move?.cancel()
        move = ValueAnimator.ofFloat(1f, -57f).apply { duration = 1050; interpolator = DecelerateInterpolator(.9f); addUpdateListener { tab = if (it.animatedFraction >= 1f) -TAB else it.animatedValue as Float; edge = 0f }; start() }
    }

    /** Lights the clock. Returns true if the touch only woke it or silenced an alarm. */
    fun touched(): Boolean {
        if (ringing != null) { ShellService.reminder?.quiet(); return true }
        val woke = lit < 1f; light(1f); stay(true, -1f); removeCallbacks(sleep); postDelayed(sleep, 5000); return woke
    }
    private fun light(to: Float) { if (to == 0f) at = On.NONE; lighting?.cancel(); lighting = ValueAnimator.ofFloat(lit, to).apply { duration = 200; addUpdateListener { lit = it.animatedValue as Float; invalidate() }; start() } }

    private val next get() = context.getSystemService(AlarmManager::class.java).nextAlarmClock
    private fun of(x: Float, y: Float) = if (lit < 1f || ringing != null) On.NONE else if (x > 635f && y < 85f) On.LIST else if (y > 610f && next != null) On.ROW else On.NONE
    fun press(x: Float, y: Float) { pressed = of(x, y); invalidate() }
    fun release(x: Float, y: Float, tap: Boolean) { val was = pressed; pressed = On.NONE; invalidate(); if (tap && was != On.NONE && of(x, y) == was) alarms?.invoke() }

    /** Moves trackpad focus on the lit clock. */
    fun step(by: Int) { at = if (by < 0) On.LIST else if (next != null) On.ROW else at; invalidate() }
    fun click() { if (at != On.NONE) alarms?.invoke() }

    // ---- Drawing

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val number = Look.text(50f, Look.semibold, INK, Paint.Align.CENTER)
    private val half = Look.text(26f, Look.regular, INK, Paint.Align.CENTER)
    private val row = Look.text(37f, Look.regular, 0xFFFAFAFA.toInt()); private val name = Look.text(33f, Look.semibold, Color.BLACK, Paint.Align.CENTER)

    /** A point on the rounded square ring, with 0 degrees at twelve o'clock. */
    private fun at(a: Float, deg: Float, then: (Float, Float) -> Unit) {
        val t = deg * PI / 180; val r = a / (abs(sin(t)).pow(4.0) + abs(cos(t)).pow(4.0)).pow(.25)
        then(360f + (r * sin(t)).toFloat(), MID - (r * cos(t)).toFloat())
    }

    override fun onDraw(c: Canvas) {
        fill.color = Color.BLACK; c.drawRect(0f, 0f, 720f, edge, fill)
        if (edge < 720f) {
            val y = if (edge > 0f) edge else tab
            c.save(); c.translate(310f, y); fill.color = 0xFF4D4D4D.toInt(); c.drawPath(MOON, fill)
            line.color = 0xFF404040.toInt(); line.strokeWidth = 2.6f; c.drawPath(ARROW, line); c.restore()
        }
        if (edge <= 0f) return
        c.save(); c.clipRect(0f, 0f, 720f, edge); c.translate(0f, edge - 720f)
        val rung = if (ringing != null) SystemClock.uptimeMillis() - since else -1L
        // While ringing, the bright face fades in over one second.
        val day = if (rung < 0) 0f else (rung / 1000f).coerceAtMost(1f)
        if (rung >= 0) dawn(c, rung)
        if (day < 1f) face(c, NIGHT, 1f - day)
        if (day > 0f) face(c, DAY, day)
        if (rung >= 0) { name.alpha = 255; Look.short(ringing!!, name, 680f).let { c.drawText(it, 0, it.length, 360f, 56f, name) } }
        else if (lit > 0f) lit(c)
        c.restore()
        if (edge >= 720f) { if (rung in 0..15_300L) postInvalidateOnAnimation() else postInvalidateDelayed(1000 - System.currentTimeMillis() % 1000) }
    }

    /** A white light in a round hole that grows for ten seconds while the dark fades over fifteen. */
    private fun dawn(c: Canvas, ms: Long) {
        fill.color = Color.WHITE; c.drawRect(0f, 0f, 720f, 720f, fill)
        val k = 1f + 19f * (if (ms >= 10_000) 1f else 1f - 2f.pow(-10f * ms / 10_000f)); val dark = 1f - ((ms - 300f) / 15_000f).coerceIn(0f, 1f)
        if (dark <= 0f) return
        val edge = 44f * k
        hole.shader = RadialGradient(360f, 325f, edge, intArrayOf(0, 0, 0x7A000000, Color.BLACK), floatArrayOf(0f, .59f, .795f, 1f), Shader.TileMode.CLAMP); hole.alpha = (dark * 255).toInt()
        c.drawRect(0f, 0f, 720f, 720f, hole)
    }
    private val hole = Paint()

    private class Tint(val rail: Int, val hours: Int, val minutes: Int, val words: Int, val hour: Int, val hourFoot: Int, val minute: Int, val minuteFoot: Int, val second: Int)

    private fun face(c: Canvas, t: Tint, alpha: Float) {
        val layer = if (alpha < 1f) c.saveLayerAlpha(0f, 0f, 720f, 720f, (alpha * 255).toInt()) else -1
        val rail = if (t === NIGHT) lit else 1f
        if (rail > 0f) {
            line.color = t.rail; line.alpha = (rail * 255).toInt(); line.strokeWidth = 12f
            val p = Path(); for (a in 0..360 step 2) at(210f, a.toFloat()) { x, y -> if (a == 0) p.moveTo(x, y) else p.lineTo(x, y) }; p.close(); c.drawPath(p, line)
        }
        line.strokeCap = Paint.Cap.BUTT
        for (m in 0 until 60) if (m % 15 !in setOf(0, 1, 14)) at(196f, m * 6f) { x0, y0 -> at(if (m % 5 == 0) 172f else 186f, m * 6f) { x1, y1 -> line.color = if (m % 5 == 0) t.hours else t.minutes; line.strokeWidth = if (m % 5 == 0) 6f else 2.5f; c.drawLine(x0, y0, x1, y1, line) } }
        line.strokeCap = Paint.Cap.ROUND
        number.color = t.words; c.drawText("12", 361f, MID - 155f, number); c.drawText("6", 360f, MID + 192f, number); c.drawText("3", 540f, MID + 18f, number); c.drawText("9", 181f, MID + 18f, number)
        val now = Calendar.getInstance(); val h = now[Calendar.HOUR_OF_DAY]; val m = now[Calendar.MINUTE]; val s = now[Calendar.SECOND]
        half.color = t.words; if (!DateFormat.is24HourFormat(context)) c.drawText(if (h < 12) "AM" else "PM", 360f, MID - 91f, half)
        c.save(); c.rotate(h % 12 * 30f + m / 2f, 360f, MID)
        // The hour hand has an open slot, 3 wide, in its tip.
        slot.reset(); slot.fillType = Path.FillType.EVEN_ODD; slot.addRoundRect(356f, MID - 104.5f, 364f, MID - 33f, floatArrayOf(4f, 4f, 4f, 4f, 0f, 0f, 0f, 0f), Path.Direction.CW); slot.addRect(358.5f, MID - 101.5f, 361.5f, MID - 84.5f, Path.Direction.CW)
        fill.color = t.hour; c.drawPath(slot, fill); fill.color = t.hourFoot; c.drawRect(356f, MID - 33f, 364f, MID, fill); c.drawCircle(360f, MID, 12.5f, fill); c.restore()
        c.save(); c.rotate(m * 6f + s / 10f, 360f, MID)
        fill.color = t.minute; c.drawRoundRect(358f, MID - 153.5f, 362f, MID - 43.5f, 2f, 2f, fill); fill.color = t.minuteFoot; c.drawRect(358f, MID - 43.5f, 362f, MID, fill); c.drawCircle(360f, MID, 12.5f, fill); c.restore()
        c.save(); c.rotate(s * 6f, 360f, MID); fill.color = t.second; c.drawRect(359f, MID - 193.5f, 361f, MID + 32.5f, fill); c.drawCircle(360f, MID, 6.5f, fill); c.restore()
        if (layer >= 0) c.restoreToCount(layer)
    }
    private val slot = Path()

    /** Draws the next alarm at the bottom and the alarm list button at the top right. */
    private fun lit(c: Canvas) {
        val n = next
        c.save(); c.translate(0f, 600f * (1f - lit) * (1f - lit))
        if (n != null) {
            if (at == On.ROW || pressed == On.ROW) { fill.color = Look.FOCUS; c.drawRect(0f, 611f, 720f, 720f, fill) }
            fill.color = 0xFF3C3C3C.toInt(); c.drawRect(0f, 610f, 720f, 612f, fill)
            val (t, a) = Bar.clock(context, n.triggerTime); val time = "$t $a".trim()
            row.typeface = Look.bold; c.drawText(time, 20f, 679f, row); val x = 20f + row.measureText(time); row.typeface = Look.regular; c.drawText("Alarm", x + 25f, 679f, row)
        }
        c.restore()
        val b = (lit * 255).toInt(); fill.color = 0xFF282828.toInt(); fill.alpha = b; c.drawRect(645f, 10f, 710f, 75f, fill)
        if (at == On.LIST || pressed == On.LIST) { fill.color = 0xFF006D91.toInt(); fill.alpha = b * 186 / 255; c.drawRect(645f, 10f, 710f, 75f, fill) }
        if (n == null) { Look.icon(c, "plus", 677.5f, 42.5f, 44f, Color.WHITE, lit); return }
        fill.color = Color.WHITE; fill.alpha = b
        for ((y, w) in LINES) c.drawRect(656.5f, 10f + y, 656.5f + w, 14f + y, fill)
        Look.icon(c, "alarm-fill", 692f, 51f, 34f, Color.WHITE, lit)
    }

    private companion object {
        const val TAB = 76f; const val INK = 0xFF7F2205.toInt(); const val MID = 305f
        val NIGHT = Tint(0xFF1F1F1F.toInt(), INK, INK, INK, 0xFFFF5400.toInt(), 0xFF282828.toInt(), 0xFFFF3C00.toInt(), 0xFF353535.toInt(), 0xFF282828.toInt())
        val DAY = 0xFF646464.toInt().let { Tint(0xFFF5F5F5.toInt(), 0xFFFF3333.toInt(), 0xFF969696.toInt(), it, it, it, it, it, 0xFF0092CC.toInt()) }
        val MOON = Path().apply {
            addCircle(48.5f, 34.7f, 15.4f, Path.Direction.CW); op(Path().apply { addCircle(56.4f, 30.5f, 14.9f, Path.Direction.CW) }, Path.Op.DIFFERENCE)
            op(Path().apply { addRoundRect(50f, 36.2f, 67.2f, 40.5f, 2.1f, 2.1f, Path.Direction.CW) }, Path.Op.UNION)
            op(Path().apply { addCircle(58f, 35.7f, 4.2f, Path.Direction.CW) }, Path.Op.UNION); op(Path().apply { addCircle(64.2f, 37.1f, 3.1f, Path.Direction.CW) }, Path.Op.UNION)
            moveTo(51.3f, 24.6f); lineTo(52.1f, 26f); lineTo(53f, 26.7f); lineTo(52.1f, 27.4f); lineTo(51.3f, 28.8f); lineTo(50.5f, 27.4f); lineTo(49.6f, 26.7f); lineTo(50.5f, 26f); close()
        }
        val ARROW = Path().apply { moveTo(39.4f, 62.6f); lineTo(49.8f, 73.4f); lineTo(60f, 62.6f) }
        val LINES = listOf(12.5f to 40f, 21.5f to 40f, 30f to 16f, 39f to 18f)
    }
}
