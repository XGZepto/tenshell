package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import dev.tenshell.kit.Page.Companion.BAR
import dev.tenshell.kit.Page.Companion.H
import dev.tenshell.kit.Page.Companion.W
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import kotlin.math.abs
import kotlin.math.max

/**
 * The panel from the right. For a held row it comes as a strip of icons under the finger, which pulls
 * their names out; let go beside them and it opens whole. MORE swaps it for the other one.
 */
class Menu(context: Context, private val pages: Pages) : View(context) {
    private inner class Panel(val acts: List<Act>, val name: String?, val text: String) {
        val shown = Glide { invalidate() }
        val wide = Glide(1f) { invalidate() }
        val width get() = STRIP + (full - STRIP) * wide.at
        val full = if (name != null) 448f else 435f
        val row = if (name != null) 80f else 88f
        val scroll = Scroll()
        val free = acts.filter { !it.last }; val low = acts.filter { it.last }
        var lit = 0
        val moreTop get() = H - if (other != null) row else 0f
        val lowTop get() = moreTop - low.size * row
        val top get() = BAR + if (name != null) 88f else 0f
        fun rest() { scroll.end = max(0f, free.size * row - (lowTop - top)) }
        /** The top of an entry; the free ones stand in the middle of their room, or on the foot where there is no heading. */
        fun y(n: Int): Float {
            if (n >= free.size) return lowTop + (n - free.size) * row
            val room = max(0f, lowTop - top - free.size * row)
            return top + (if (name != null) room / 2 else room) + n * row - scroll.at
        }
        fun act(n: Int) = if (n < free.size) free.getOrNull(n) else low.getOrNull(n - free.size)
        fun at(y: Float) = when { y >= moreTop -> acts.size; else -> acts.indices.firstOrNull { y >= y(it) && y < y(it) + row && (it >= free.size || y < lowTop) } ?: -1 }
    }

    private var front: Panel? = null
    private var other: Panel? = null
    private var gone: Panel? = null     // on its way out
    val up get() = front != null
    private var held = false            // the finger that brought it is still down
    private var on = false; private var under = -1
    private var named = -1; private val pull = Glide { invalidate() }
    private var pressed = -1; private var pressedAt = 0L
    var closed: () -> Unit = {}

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint().apply { shader = LinearGradient(-12f, 0f, 0f, 0f, 0, 0x3D000000, Shader.TileMode.CLAMP) }
    private val words = Look.text(32f, Look.regular, Color.WHITE)
    private val second = Look.text(24f, Look.light, 0xFFBDBDBD.toInt())
    private val key = Look.text(19f, Look.regular, 0xFF9A9A9A.toInt(), Paint.Align.RIGHT)
    private val more = Look.text(24f, Look.regular, 0xFF0092CC.toInt())

    fun open(acts: List<Act>, name: String? = null, more: Held? = null) = show(Panel(acts, name, ""), more?.let { Panel(it.acts, it.title, it.text) })
    fun open(of: Held, more: List<Act>) = show(Panel(of.acts, of.title, of.text), if (more.isEmpty()) null else Panel(more, null, ""))
    /** Under a finger that stays down: [finger] and [let] follow. */
    fun hold(of: Held, more: List<Act>) {
        open(of, more); val p = front!!
        held = true; on = false; under = -1; named = -1; pull.set(0f); p.wide.set(0f); p.shown.go(1f, 260f)
    }

    private fun show(p: Panel, with: Panel?) {
        gone = null; other = with; front = p; held = false; pressed = -1
        p.rest(); with?.rest()
        p.lit = p.acts.indexOfFirst { it.on }.coerceAtLeast(0)
        if (p.name == null) pages.top.foot.main?.let { m -> p.acts.indexOfFirst { it.name == m.name }.let { if (it >= 0) p.lit = it } }
        see(p); p.shown.set(0f); p.shown.go(1f, if (p.name != null) 260f else 300f, ease = if (p.name != null) Swipe::outCubic else Glide::outQuart)
        pages.top.bottom.half = p.name != null
        requestFocus(); invalidate()
    }

    fun close() { val p = front ?: return; front = null; other = null; held = false; gone = p; pages.top.bottom.half = false; p.shown.go(0f, 260f) { gone = null }; closed(); invalidate() }

    private fun swap() {
        val p = front ?: return; val o = other ?: return
        front = o; other = p; gone = p; o.rest(); o.wide.set(1f); o.lit = o.acts.indexOfFirst { it.on }.coerceAtLeast(0); see(o)
        p.shown.go(0f, 300f) { gone = null }; o.shown.set(0f); o.shown.go(1f, 300f, ease = Glide::outQuart)
        pages.top.bottom.half = o.name != null
    }

    private fun run(n: Int) {
        val p = front ?: return
        if (n == p.acts.size && other != null) { swap(); return }
        val a = p.act(n) ?: return
        if (!a.on) return
        p.lit = n; close(); a.run()
    }

    // ---- drawing

    override fun onDraw(c: Canvas) {
        gone?.let { panel(c, it) }
        front?.let { panel(c, it) }
        val p = front ?: return
        if (p.scroll.step(android.view.Choreographer.getInstance().frameTimeNanos)) postInvalidateOnAnimation()
    }

    private fun panel(c: Canvas, p: Panel) {
        val dark = Look.colors(context).surface != -1
        val w = p.width; val x = W - w * p.shown.at
        val ground = if (dark) 0xFF1E1E1E.toInt() else Color.BLACK; val rule = if (dark) 0xFF343434.toInt() else 0xFF191919.toInt()
        c.save(); c.translate(x, 0f); c.drawRect(-12f, BAR, 0f, H, shade); c.restore()
        c.save(); c.clipRect(x, BAR, W, H); c.translate(x, 0f)
        fill.color = ground; c.drawRect(0f, BAR, w, H, fill)
        val open = p.wide.at
        if (p.name != null && open > 0f) {
            fill.color = Look.fade(0xFF282828.toInt(), open); c.drawRect(0f, BAR, w, BAR + 88f, fill)
            words.alpha = (255 * open).toInt(); second.alpha = (255 * open).toInt()
            c.drawText(Look.short(p.name, words, p.full - 32f), 0, Look.short(p.name, words, p.full - 32f).length, 16f, BAR + if (p.text.isEmpty()) 55f else 38f, words)
            if (p.text.isNotEmpty()) { val t = Look.short(p.text.replace('\n', ' '), second, p.full - 32f); c.drawText(t, 0, t.length, 16f, BAR + 73f, second) }
            words.alpha = 255; second.alpha = 255
        }
        c.save(); c.clipRect(0f, p.top, w, p.lowTop)
        for (n in p.free.indices) entry(c, p, n, w, open, rule)
        c.restore()
        for (n in p.low.indices) entry(c, p, p.free.size + n, w, open, rule)
        if (other != null || gone === p && p.moreTop < H) {
            val y = H - p.row; val n = p.acts.size
            if (n == p.lit && p === front && open == 1f) { fill.color = Look.FOCUS; c.drawRect(0f, y, w, H, fill) }
            sheet(c, n, y, w, p.row)
            val ink = if (n == p.lit) Color.WHITE else more.color
            Look.icon(c, if (p.name != null) "arrow-right" else "arrow-left", 48f, y + p.row / 2, 40f, ink)
            if (open > .5f) { val keep = more.color; more.color = ink; c.drawText("MORE", 96f, y + p.row / 2 + 9f, more); more.color = keep }
        }
        c.restore()
        if (p === front && held && named >= 0 && pull.at > 0f && named < p.acts.size) tag(c, p, rule, ground)
    }

    private fun entry(c: Canvas, p: Panel, n: Int, w: Float, open: Float, rule: Int) {
        val y = p.y(n); val a = p.act(n) ?: return; val faded = if (a.on) 1f else .4f
        if (y > H || y + p.row < BAR) return
        if (n == p.lit) { fill.color = Look.FOCUS; c.drawRect(0f, y, w, y + p.row, fill) }
        if (p === front) sheet(c, n, y, w, p.row)
        Look.icon(c, a.icon, if (open == 0f) STRIP / 2 else STRIP / 2 + (48f - STRIP / 2) * open, y + p.row / 2 - 1f, 48f, Color.WHITE, faded)
        if (open > .3f) {
            words.alpha = (255 * faded).toInt()
            val t = Look.short(a.name, words, p.full - 136f); c.drawText(t, 0, t.length, 96f, y + p.row / 2 + 10f, words); words.alpha = 255
            if (open == 1f && p.shown.at == 1f) a.letter?.let { c.drawText(it, p.full - 12f, y + 24f, key) }
        }
        fill.color = rule; c.drawRect(0f, y + p.row - 2f, w, y + p.row, fill)
    }

    /** What a finger rests on grows lighter after a tenth of a second. */
    private fun sheet(c: Canvas, n: Int, y: Float, w: Float, h: Float) {
        if (n != pressed || held) return
        val t = android.os.SystemClock.uptimeMillis() - pressedAt
        if (t < 100) { postInvalidateDelayed(100 - t); return }
        fill.color = 0x26FFFFFF; c.drawRect(0f, y, w, y + h, fill)
    }

    private fun tag(c: Canvas, p: Panel, rule: Int, ground: Int) {
        val a = p.act(named) ?: return; val y = p.y(named); val x = W - STRIP - (435f - STRIP) * pull.at
        c.save(); c.clipRect(x, y, W, y + p.row); c.translate(x, 0f)
        fill.color = if (named == p.lit) Look.FOCUS else ground; c.drawRect(0f, y, 435f, y + p.row, fill)
        Look.icon(c, a.icon, 48f, y + p.row / 2 - 1f, 48f, Color.WHITE); c.drawText(a.name, 96f, y + p.row / 2 + 10f, words)
        fill.color = 0xFF0092CC.toInt(); c.drawRect(0f, y, 4f, y + p.row, fill)
        fill.color = rule; c.drawRect(0f, y + p.row - 2f, 435f, y + p.row, fill)
        c.restore()
    }

    // ---- the finger that brought it

    fun finger(x: Float, y: Float) {
        val p = front ?: return
        if (!held) return
        if (x >= W - STRIP) on = true
        if (!on) return
        val n = p.at(y).let { if (it >= p.acts.size) -1 else it }
        if (n == under) return
        under = n
        pull.go(0f, 50f * pull.at, ease = Swipe::outQuad) { named = under; if (named >= 0) pull.go(1f, 100f, ease = Swipe::outQuad) }
    }

    fun let() {
        val p = front ?: return
        if (!held) return
        held = false
        if (under >= 0 && p.act(under)?.on == true) run(under) else p.wide.go(1f, 300f)
        invalidate()
    }

    // ---- fingers after it

    private val speed = VelocityTracker.obtain()
    private var y0 = 0f; private var last = 0f; private var drags = false
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val p = front ?: return false
        if (held) return true
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (e.x < W - p.width) { close(); return true }
                y0 = e.y; last = e.y; drags = false; p.scroll.grab(); pressed = p.at(e.y); pressedAt = android.os.SystemClock.uptimeMillis(); invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!drags && abs(e.y - y0) > 12 && p.scroll.end > 0) { drags = true; pressed = -1; last = e.y }
                if (drags) { p.scroll.drag(e.y - last); last = e.y; invalidate() }
                else if (pressed >= 0 && p.at(e.y) != pressed) { pressed = -1; invalidate() }
            }
            MotionEvent.ACTION_UP -> {
                val n = pressed; pressed = -1
                if (drags) { speed.computeCurrentVelocity(1000); p.scroll.release(-speed.yVelocity, System.nanoTime()) } else if (n >= 0) run(n)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; invalidate() }
        }
        return true
    }

    // ---- keys

    fun key(code: Int, e: KeyEvent): Boolean {
        val p = front ?: return false
        if (p.wide.to != 1f) { held = false; p.wide.go(1f, 300f) }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> step(p, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> step(p, 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) run(p.lit)
            KeyEvent.KEYCODE_MENU -> if (e.repeatCount == 0) close()
            KeyEvent.KEYCODE_DEL -> p.acts.indexOfFirst { it.letter == "Del" }.let { if (it >= 0) run(it) }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {}
            else -> {
                val ch = e.unicodeChar.toChar().uppercase()
                val n = p.acts.indexOfFirst { it.letter == ch }
                if (n >= 0) run(n) else return code != KeyEvent.KEYCODE_BACK
            }
        }
        return true
    }

    private fun step(p: Panel, by: Int) {
        val end = p.acts.size - if (other != null) 0 else 1
        var n = p.lit + by
        while (n in p.acts.indices && p.act(n)?.on == false) n += by
        if (n in 0..end) { p.lit = n; see(p); invalidate() }
    }
    private fun see(p: Panel) {
        if (p.lit >= p.free.size) return
        val y = p.lit * p.row; val room = p.lowTop - p.top
        if (y < p.scroll.at) p.scroll.to(y) else if (y + p.row > p.scroll.at + room) p.scroll.to(y + p.row - room)
    }

    private companion object { const val STRIP = 83f }
}

/** What is held or stood on, and what can be done with it. */
class Held(val title: String, val text: String, val acts: List<Act>)
