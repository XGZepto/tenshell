package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.View
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look
import kotlin.math.abs
import kotlin.math.hypot

/** The bar at a page's foot: Back or the side panel, up to three things to do, the menu. */
class Foot(context: Context) : View(context) {
    enum class Start { NONE, BACK, PANEL }
    private class Stop(val act: Act?, val x: Float, val from: Float, val to: Float, val what: Int)

    var start = Start.NONE
    var left: Act? = null
    var main: Act? = null       // the disc
    var middle: Act? = null     // instead of a disc
    var right: Act? = null
    var dots = false
    var dark = false
    /** Named buttons side by side in place of all these, as over a selection. */
    var row: List<Act>? = null
    var half = false
        set(on) { if (field != on) { field = on; invalidate() } }
    var onStart: () -> Unit = {}
    var onDots: () -> Unit = {}

    private var stops = listOf<Stop>()
    private var pressed = -1
    var lit = -1; private set
    private val glow = Glide { invalidate() }
    private var fading = -1; private val fade = Glide { invalidate() }
    private val small = Look.text(19f, Look.regular, 0, Paint.Align.CENTER)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cut = Path()

    fun set(change: Foot.() -> Unit) {
        change()
        stops = buildList {
            val r = row
            if (r != null) for ((n, a) in r.withIndex()) { val x = PLACES[r.size.coerceIn(1, 4) - 1][n]; add(Stop(a, x, x - 60, x + 60, NAMED)) }
            else {
                if (start == Start.BACK) add(Stop(null, 48f, 0f, 110f, BEGIN)) else if (start == Start.PANEL) add(Stop(null, 48f, 0f, 96f, BEGIN))
                left?.let { add(Stop(it, 220f, 160f, 280f, NAMED)) }
                main?.let { add(Stop(it, 360f, 290f, 430f, DISC)) }
                middle?.let { add(Stop(it, 360f, 300f, 420f, NAMED)) }
                right?.let { add(Stop(it, 500f, 440f, 560f, NAMED)) }
            }
            if (dots) add(Stop(null, 671f, 622f, 720f, DOTS))
        }
        if (lit >= stops.size) lit = -1
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val colors = Look.colors(context); val bright = !dark && colors.surface == -1
        val ink = if (dark) Color.WHITE else colors.text
        p.color = if (dark) 0xFF282828.toInt() else colors.chrome; c.drawRect(0f, UP, 720f, TALL.toFloat(), p)
        val sheet = if (bright) 0x1A000000 else 0x26FFFFFF
        for ((n, s) in stops.withIndex()) {
            val faded = if (half) .5f else if (s.act?.on == false) .4f else 1f
            val on = n == pressed || n == lit
            val strength = if (on) 1f else if (n == fading) fade.at else 0f
            if (strength > 0f) {
                p.color = sheet; p.alpha = (Color.alpha(sheet) * strength).toInt()
                when {
                    s.what == DISC -> c.drawRect(296f, UP, 424f, TALL.toFloat(), p)
                    s.what == BEGIN && start == Start.BACK -> { cut.rewind(); cut.moveTo(0f, UP); cut.lineTo(111.5f, UP); cut.lineTo(94.5f, TALL.toFloat()); cut.lineTo(0f, TALL.toFloat()); cut.close(); c.drawPath(cut, p) }
                    else -> c.drawRect(s.from, UP, s.to, TALL.toFloat(), p)
                }
            }
            when (s.what) {
                BEGIN -> if (start == Start.BACK) {
                    p.color = Look.fade(ink, faded); p.strokeWidth = 3f; p.strokeCap = Paint.Cap.ROUND
                    c.drawLine(56f, UP + 33f, 40f, UP + 48f, p); c.drawLine(40f, UP + 48f, 56f, UP + 63f, p)
                    p.strokeCap = Paint.Cap.BUTT; p.strokeWidth = 2.5f; p.color = Look.ACCENT
                    c.drawLine(102f, UP + 8f, 88f, UP + 88f, p)
                } else { p.color = Look.fade(ink, faded); for (i in -1..1) c.drawRect(32f, UP + 46.5f + i * 11f, 64f, UP + 49.5f + i * 11f, p) }
                DOTS -> { p.color = Look.fade(ink, faded); for (i in -1..1) c.drawCircle(671f, UP + 48f + i * 11.5f, 2.6f, p) }
                DISC -> {
                    val g = if (on) maxOf(glow.at, 0f) else glow.at
                    p.color = Look.fade(Look.mix(DISC_INK, Look.FOCUS, g), faded); c.drawCircle(360f, UP + 16f, 48f + 5f * g, p)
                    Look.icon(c, s.act!!.icon, 360f, UP + 16f, 48f, 0xFFF0F0F0.toInt(), faded)
                    small.color = Look.fade(ink, faded); c.drawText(s.act.name, 360f, UP + 88f, small)
                }
                NAMED -> {
                    Look.icon(c, s.act!!.icon, s.x, UP + 36f, 48f, ink, faded)
                    small.color = Look.fade(ink, faded); c.drawText(s.act.name, s.x, UP + 88f, small)
                }
            }
        }
    }

    private fun at(x: Float, y: Float): Int = stops.indexOfFirst { s ->
        s.act?.on != false && if (s.what == DISC) hypot(x - 360f, y - UP - 16f) < 60f || (y >= UP && abs(x - 360f) < 64f) else y >= UP && x >= s.from && x < s.to
    }

    private var near = true
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (half) return false; val n = at(e.x, e.y); if (n < 0) return e.y >= UP; light(-1); press(n); near = true }
            MotionEvent.ACTION_MOVE -> if (pressed >= 0 && at(e.x, e.y) != pressed) let()
            MotionEvent.ACTION_CANCEL -> let()
            MotionEvent.ACTION_UP -> { val n = pressed; let(); if (n >= 0) run(n) }
        }
        return true
    }

    private fun press(n: Int) { pressed = n; if (stops[n].what == DISC) glow.go(1f, 300f); invalidate() }
    private fun let() {
        val n = pressed; pressed = -1
        if (n >= 0) { if (stops.getOrNull(n)?.what == DISC) glow.go(0f, 300f); fading = n; fade.set(1f); fade.go(0f, 300f) }
    }

    private fun run(n: Int) { val s = stops.getOrNull(n) ?: return; if (s.act?.on == false) return; when (s.what) { BEGIN -> onStart(); DOTS -> onDots(); else -> s.act!!.run() } }

    // ---- the trackpad

    fun light(n: Int) { if (lit == n) return; lit = n; val disc = stops.getOrNull(n)?.what == DISC; if (disc) glow.go(1f, 300f) else if (glow.to != 0f) glow.go(0f, 300f); invalidate() }
    /** From above onto the bar: the main action, or the first there is. */
    fun enter(): Boolean { if (stops.isEmpty()) return false; light(stops.indexOfFirst { it.what == DISC }.takeIf { it >= 0 } ?: stops.indexOfFirst { it.what == NAMED && it.act!!.on }.coerceAtLeast(0)); return true }
    fun step(by: Int) { var n = lit + by; while (n in stops.indices && stops[n].act?.on == false) n += by; if (n in stops.indices) light(n) }
    fun click() { if (lit >= 0) run(lit) }

    companion object {
        const val TALL = 160; const val UP = 64f
        private const val BEGIN = 0; private const val NAMED = 1; private const val DISC = 2; private const val DOTS = 3
        private const val DISC_INK = 0xFF0092CC.toInt()
        private val PLACES = listOf(listOf(360f), listOf(48f, 360f), listOf(48f, 226f, 494f), listOf(48f, 196f, 344f, 492f))
    }
}
