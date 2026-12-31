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

/** One tab in an app's bottom bar. */
class Tab(val name: String, val icon: String, val fresh: Int = 0)

/** A page's bottom bar with Back or side panel, up to three actions and the menu. */
class Foot(context: Context) : View(context) {
    enum class Start { NONE, BACK, PANEL }
    private class Stop(val act: Act?, val x: Float, val from: Float, val to: Float, val what: Int)

    var start = Start.NONE
    var left: Act? = null
    var main: Act? = null       // the round button
    var disc = DISC_INK
    var middle: Act? = null     // used instead of the round button
    var right: Act? = null
    var dots = false
    var dark = false
    /** Tabs shown instead of the buttons, and the index of the open tab. */
    var tabs: List<Tab>? = null
    var open = 0
    /** Two labelled buttons left of center, as on Settings pages. */
    var pair: List<Act>? = null
    /** A row of labelled buttons shown instead of the others, for example during selection. */
    var row: List<Act>? = null
    var half = false
        set(on) { if (field != on) { field = on; invalidate() } }
    var onStart: () -> Unit = {}
    var onDots: () -> Unit = {}
    var onTab: (Int) -> Unit = {}

    private var stops = listOf<Stop>()
    private var pressed = -1
    var lit = -1; private set
    private val glow = Glide { invalidate() }
    private var fading = -1; private val fade = Glide { invalidate() }
    private val small = Look.text(20f, Look.regular, 0, Paint.Align.CENTER)
    private val count = Look.text(17f, Look.semibold, Color.WHITE, Paint.Align.CENTER)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cut = Path()

    fun set(change: Foot.() -> Unit) {
        change()
        stops = buildList {
            val r = row; val t = tabs
            if (t != null) for ((n, a) in t.withIndex()) { val w = 720f / t.size; add(Stop(null, w * (n + .5f), w * n, w * (n + 1), TAB)) }
            else if (r != null) for ((n, a) in r.withIndex()) { val x = PLACES[r.size.coerceIn(1, 4) - 1][n]; add(Stop(a, x, x - 60, x + 60, NAMED)) }
            else {
                if (start == Start.BACK) add(Stop(null, 48f, 0f, 110f, BEGIN)) else if (start == Start.PANEL) add(Stop(null, 48f, 0f, 96f, BEGIN))
                pair?.let { for ((n, a) in it.withIndex()) add(Stop(a, 281f + 155f * n, 208f + 155f * n, 354f + 155f * n, NAMED)) }
                left?.let { add(Stop(it, 220f, 160f, 280f, NAMED)) }
                main?.let { add(Stop(it, 360f, 290f, 430f, DISC)) }
                middle?.let { add(Stop(it, 360f, 300f, 420f, NAMED)) }
                right?.let { add(Stop(it, 500f, 440f, 560f, NAMED)) }
            }
            if (dots && t == null) add(Stop(null, 671f, 622f, 720f, DOTS))
        }
        if (lit >= stops.size) lit = -1
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val colors = Look.colors(context); val bright = !dark && colors.bright
        val ink = if (dark) Color.WHITE else colors.text
        p.color = if (dark) 0xFF282828.toInt() else colors.chrome; c.drawRect(0f, UP, 720f, TALL.toFloat(), p)
        if (tabs != null) { p.color = Look.fade(colors.text, .12f); c.drawRect(0f, UP, 720f, UP + 1, p) }
        val sheet = if (bright) 0x1A000000 else 0x26FFFFFF
        for ((n, s) in stops.withIndex()) {
            val faded = if (half) .5f else if (s.act?.on == false) .4f else 1f
            val on = n == pressed || n == lit
            val strength = if (on) 1f else if (n == fading) fade.at else 0f
            // A button with trackpad focus is blue, like a list row.
            val blue = n == lit && n != pressed && (s.what == NAMED || s.what == BEGIN)
            val ink = if (blue) Color.WHITE else ink
            if (strength > 0f) {
                p.color = if (blue) Look.FOCUS else sheet; if (!blue) p.alpha = (Color.alpha(sheet) * strength).toInt()
                when {
                    s.what == DISC -> c.drawRect(296f, UP, 424f, TALL.toFloat(), p)
                    s.what == BEGIN && start == Start.BACK -> { cut.rewind(); cut.moveTo(0f, UP); cut.lineTo(111.5f, UP); cut.lineTo(94.5f, TALL.toFloat()); cut.lineTo(0f, TALL.toFloat()); cut.close(); c.drawPath(cut, p) }
                    blue && s.what == NAMED && row == null -> c.drawRect(s.x - 72f, UP, s.x + 72f, TALL.toFloat(), p)
                    else -> c.drawRect(s.from, UP, s.to, TALL.toFloat(), p)
                }
            }
            when (s.what) {
                TAB -> tab(c, n, s, n == lit, ink, bright, faded)
                BEGIN -> if (start == Start.BACK) {
                    p.color = Look.fade(ink, faded); p.strokeWidth = 3f; p.strokeCap = Paint.Cap.ROUND
                    c.drawLine(56f, UP + 33f, 40f, UP + 48f, p); c.drawLine(40f, UP + 48f, 56f, UP + 63f, p)
                    p.strokeCap = Paint.Cap.BUTT; p.strokeWidth = 2.5f; p.color = if (blue) 0 else Look.ACCENT
                    c.drawLine(102f, UP + 8f, 88f, UP + 88f, p)
                } else { p.color = Look.fade(ink, faded); for (i in -1..1) c.drawRect(32f, UP + 46.5f + i * 11f, 64f, UP + 49.5f + i * 11f, p) }
                DOTS -> { p.color = Look.fade(ink, faded); for (i in -1..1) c.drawCircle(671f, UP + 48f + i * 11.5f, 2.6f, p) }
                DISC -> {
                    val g = if (on) maxOf(glow.at, 0f) else glow.at
                    p.color = Look.fade(Look.mix(disc, Look.FOCUS, g), faded); c.drawCircle(360f, UP + 16f, 48f + 5f * g, p)
                    Look.mark(c, s.act!!.icon, 360f, UP + 16f, 0xFFF0F0F0.toInt(), faded)
                    small.color = Look.fade(ink, faded); c.drawText(s.act.name, 360f, UP + 88f, small)
                }
                NAMED -> {
                    Look.mark(c, s.act!!.icon, s.x, UP + 36f, ink, faded)
                    small.color = Look.fade(ink, faded); c.drawText(s.act.name, s.x, UP + 88f, small)
                }
            }
        }
    }

    private fun tab(c: Canvas, n: Int, s: Stop, lit: Boolean, ink: Int, bright: Boolean, faded: Float) {
        val t = tabs!![n]; val on = n == open
        if (lit) { p.color = Look.FOCUS; c.drawRect(s.from, UP, s.to, TALL.toFloat(), p) }
        else if (on) { p.color = Look.ACCENT; c.drawRect(s.from, UP, s.to, UP + 4f, p) }
        else if (n == pressed) { p.color = if (bright) 0xFFB0B0B0.toInt() else 0xFF444444.toInt(); c.drawRect(s.from, UP, s.to, UP + 4f, p) }
        val tint = if (lit) Color.WHITE else if (on) Look.ACCENT else ink
        Look.mark(c, t.icon, s.x, UP + 35f, tint, faded)
        small.color = Look.fade(if (on && !lit && !bright) Look.mix(Look.ACCENT, Color.WHITE, .67f) else tint, faded)
        c.drawText(t.name, s.x, UP + 88f, small)
        if (t.fresh > 0) {
            val w = if (t.fresh > 9) 34f else 24f
            p.color = Item.RED; c.drawRoundRect(s.x + 25f - w / 2, UP + 5f, s.x + 25f + w / 2, UP + 29f, 12f, 12f, p)
            c.drawText(if (t.fresh > 99) "99" else "${t.fresh}", s.x + 25f, UP + 22.5f, count)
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

    private fun run(n: Int) { val s = stops.getOrNull(n) ?: return; if (s.act?.on == false) return; when (s.what) { BEGIN -> onStart(); DOTS -> onDots(); TAB -> onTab(n); else -> s.act!!.run() } }

    // ---- Trackpad

    fun light(n: Int) { if (lit == n) return; lit = n; val disc = stops.getOrNull(n)?.what == DISC; if (disc) glow.go(1f, 300f) else if (glow.to != 0f) glow.go(0f, 300f); invalidate() }
    /** Moves focus into the bar, to the main action or else the first enabled one. */
    fun enter(): Boolean { if (stops.isEmpty()) return false; light(if (tabs != null) open else stops.indexOfFirst { it.what == DISC }.takeIf { it >= 0 } ?: stops.indexOfFirst { it.what == NAMED && it.act!!.on }.coerceAtLeast(0)); return true }
    fun step(by: Int) { var n = lit + by; while (n in stops.indices && stops[n].act?.on == false) n += by; if (n in stops.indices) light(n) }
    fun click() { if (lit >= 0) run(lit) }

    companion object {
        const val TALL = 160; const val UP = 64f
        private const val BEGIN = 0; private const val NAMED = 1; private const val DISC = 2; private const val DOTS = 3; private const val TAB = 4
        private const val DISC_INK = 0xFF0092CC.toInt()
        private val PLACES = listOf(listOf(360f), listOf(48f, 360f), listOf(48f, 226f, 494f), listOf(48f, 196f, 344f, 492f))
    }
}
