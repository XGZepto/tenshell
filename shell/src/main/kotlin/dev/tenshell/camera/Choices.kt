package dev.tenshell.camera

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import dev.tenshell.kit.Glide
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look
import kotlin.math.abs

/** The settings panel from the right. Every choice closes it, except on the Settings page. */
internal class Choices(context: Context, private val a: CameraActivity) : View(context) {
    /** ROW: icons for all values. LIST: opens a page of values. STEP: a tap moves to the next value. */
    private enum class Kind { ROW, LIST, STEP, PAGE }
    private class Row(val kind: Kind, val of: Option?, val name: String, val icon: String, val on: Boolean = true)
    private inner class Panel(val name: String?, val rows: List<Row>, val picks: Option?, val bar: Boolean) {
        val shown = Glide { invalidate() }
        val count get() = picks?.values?.size ?: rows.size
        val top get() = if (name != null) 88f else 0f
        val low get() = when { bar -> 619f; name != null -> 624f; else -> 720f }
        val tall get() = minOf(96f, (low - top) / count)
        fun y(n: Int) = top + (low - top - count * tall) / 2 + n * tall
        fun at(y: Float) = (0 until count).firstOrNull { y >= y(it) && y < y(it) + tall } ?: -1
        var lit = if (bar) count else picks?.let { a.wish[it] } ?: 0
        /** The mode under the highlight. */
        var spot = a.wish[Wish.MODE]
    }

    private var front: Panel? = null; private var under: Panel? = null; private var gone: Panel? = null
    val up get() = front != null
    private val dim = Glide { invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val wire = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f }
    private val shade = Paint().apply { shader = LinearGradient(-13f, 0f, 0f, 0f, 0, 0x66000000, Shader.TileMode.CLAMP) }
    private val name = Look.text(32f, Look.regular, 0xFFFAFAFA.toInt()); private val second = Look.text(24f, Look.light, 0xFF909090.toInt())
    private val tag = Look.text(20f, Look.regular, Color.WHITE, Paint.Align.CENTER); private val mark = Look.text(26f, Look.semibold, Color.WHITE, Paint.Align.CENTER)
    private val key = Look.text(19f, Look.regular, 0xFF9A9A9A.toInt(), Paint.Align.RIGHT)

    private fun main() = Panel(null, buildList {
        if (a.films) { add(Row(Kind.STEP, Wish.SIZE, "", "")) } else {
            add(Row(Kind.ROW, Wish.FLASH, "", "", a.lens.lit)); add(Row(Kind.ROW, Wish.TIMER, "", "")); add(Row(Kind.ROW, Wish.RATIO, "", ""))
            add(Row(Kind.LIST, Wish.SCENE, "", "")); add(Row(Kind.STEP, Wish.HDR, "", "", android.hardware.camera2.CaptureRequest.CONTROL_SCENE_MODE_HDR in a.lens.scenes))
        }
        add(Row(Kind.PAGE, null, "Settings", "gear"))
    }, null, !a.films && !a.card)
    private fun settings() = Panel("Settings", buildList {
        for (o in listOf(Wish.GRID, Wish.PLACE, Wish.SIZE, Wish.STEADY, Wish.SOUND) + if (a.card) emptyList() else listOf(Wish.CODES)) add(Row(Kind.STEP, o, "", ""))
    }, null, false)

    fun open() { val p = main(); gone = null; under = null; front = p; p.shown.set(0f); p.shown.go(1f, 300f, ease = Glide::outQuart); dim.go(1f, 200f); visibility = VISIBLE; requestFocus() }
    fun close() {
        val p = front ?: return; front = null; under = null; gone = p; pull = 0f
        p.shown.go(0f, 300f, ease = ::inOutQuart) { gone = null; visibility = GONE }; dim.go(0f, 300f); a.deck.requestFocus()
    }
    private fun enter(p: Panel) { under = front; gone = null; front = p; p.shown.set(0f); p.shown.go(1f, 300f, ease = Glide::outQuart) }
    /** Goes back one page, or closes. */
    fun back() { val p = front ?: return; val u = under; if (u == null) { close(); return }; front = u; under = null; gone = p; pull = 0f; p.shown.go(0f, 300f, ease = ::inOutQuart) { gone = null } }
    private fun inOutQuart(t: Float) = if (t < .5f) 8 * t * t * t * t else 1 - (2 - 2 * t).let { it * it * it * it } / 2

    private fun choose(p: Panel, n: Int, value: Int = -1) {
        p.picks?.let { o -> a.choose(o, n); close(); return }
        val r = p.rows.getOrNull(n) ?: return
        if (!r.on) return
        when (r.kind) {
            Kind.PAGE -> enter(settings())
            Kind.LIST -> enter(Panel(r.of!!.name, emptyList(), r.of, false))
            else -> { val o = r.of!!; a.choose(o, if (value >= 0) value else (a.wish[o] + 1) % o.values.size, p.name == null); if (p.name == null) close() else invalidate() }
        }
    }
    private fun mode(n: Int) { a.choose(Wish.MODE, n); close() }

    // ---- Drawing

    override fun onDraw(c: Canvas) {
        fill.color = Color.argb((178 * dim.at).toInt(), 0, 0, 0); c.drawRect(0f, 0f, 720f, 720f, fill)
        under?.let { panel(c, it) }
        if (gone != null && front != null) { panel(c, front!!); panel(c, gone!!) } else { gone?.let { panel(c, it) }; front?.let { panel(c, it) } }
    }

    private fun panel(c: Canvas, p: Panel) {
        c.save(); c.translate(720f - WIDE * p.shown.at + if (p === front) pull else 0f, 0f)
        c.drawRect(-13f, 0f, 0f, 720f, shade); fill.color = 0xFF1E1E1E.toInt(); c.drawRect(0f, 0f, WIDE, 720f, fill)
        if (p.name != null) { fill.color = BAND; c.drawRect(0f, 0f, WIDE, 88f, fill); c.drawText(p.name, 29f, 55f, name) }
        for (n in 0 until p.count) {
            val y = p.y(n)
            if (n == 0) { fill.color = RULE; c.drawRect(0f, y - 2f, WIDE, y, fill) }
            row(c, p, n, y); fill.color = RULE; c.drawRect(0f, y + p.tall - 2f, WIDE, y + p.tall, fill)
        }
        if (p.name != null) {
            fill.color = if (pressed == BACK && p === front) Look.FOCUS else BAND; c.drawRect(0f, 624f, WIDE, 720f, fill)
            Look.mark(c, "caret-left", 48f, 672f, Color.WHITE); c.drawText("Back", 88f, 682f, name)
        }
        if (p.bar) {
            fill.color = BAND; c.drawRect(0f, 619f, WIDE, 720f, fill)
            val o = Wish.MODE; val w = WIDE / o.values.size
            for (n in o.values.indices) {
                val on = a.wish[o] == n; val x = n * w
                if (p.lit == p.count && p.spot == n && keys) { fill.color = Look.FOCUS; c.drawRect(x, 619f, x + w, 720f, fill) }
                if (on) { fill.color = Look.ACCENT; c.drawRect(x, 619f, x + w, 623f, fill) }
                val ink = if (on && !(p.lit == p.count && p.spot == n && keys)) Look.ACCENT else Color.WHITE
                Look.icon(c, o.icons[n], x + w / 2, 660f, 52f, ink); tag.color = ink; c.drawText(o.values[n], x + w / 2, 707f, tag)
            }
        }
        c.restore()
    }

    private fun row(c: Canvas, p: Panel, n: Int, y: Float) {
        val lit = n == p.lit && keys && p === front; val touched = pressed == n && p === front
        p.picks?.let { o ->
            if (a.wish[o] == n || lit) { fill.color = if (lit) Look.FOCUS else Look.ACCENT; c.drawRect(0f, y, WIDE, y + p.tall - 2f, fill) }
            if (touched) { fill.color = 0x26FFFFFF; c.drawRect(0f, y, WIDE, y + p.tall, fill) }
            sign(c, o.icons[n], 61f, y + 47f, Color.WHITE, 1f); name.alpha = 255; c.drawText(o.values[n], 113f, y + 58f, name); return
        }
        val r = p.rows[n]; val part = if (r.on) 1f else .3f
        if (lit) { fill.color = Look.FOCUS; c.drawRect(0f, y, WIDE, y + p.tall - 2f, fill) } else if (touched) { fill.color = 0x26FFFFFF; c.drawRect(0f, y, WIDE, y + p.tall, fill) }
        val o = r.of; name.alpha = (255 * part).toInt(); second.alpha = name.alpha; second.color = Look.fade(if (lit) 0xFFD0D0D0.toInt() else 0xFF909090.toInt(), part)
        if (r.kind == Kind.ROW) {
            c.drawText(o!!.name, 37f, y + 58f, name)
            for (v in o.icons.indices) sign(c, o.icons[v], 315f + 88f * v, y + 47f, if (a.wish[o] == v) if (lit) Color.WHITE else Look.ACCENT else if (lit) 0x8CFFFFFF.toInt() else Color.WHITE, part)
        } else if (o == null) { Look.icon(c, r.icon, 61f, y + 47f, 52f, Color.WHITE); c.drawText(r.name, 113f, y + 58f, name) }
        else {
            val v = a.wish[o]; sign(c, o.icons[v], 61f, y + 47f, Color.WHITE, part)
            c.drawText(if (r.kind == Kind.LIST || p.name == null) o.values[v] else o.name, 113f, y + 44f, name); c.drawText(if (r.kind == Kind.LIST || p.name == null) o.name else o.values[v], 113f, y + 76f, second)
        }
        if (r.kind == Kind.LIST || r.kind == Kind.PAGE) Look.icon(c, "caret-right", WIDE - 40f, y + 47f, 36f, 0xFFB4B4B4.toInt())
        else if (p.name == null && r.kind != Kind.ROW) o?.letter?.let { c.drawText(it, WIDE - 12f, y + 24f, key) }
        if (r.kind == Kind.ROW) o?.letter?.let { c.drawText(it, WIDE - 12f, y + 24f, key) }
        name.alpha = 255
    }

    /** An icon, or a short text in a frame where no icon fits. */
    fun sign(c: Canvas, what: String, x: Float, y: Float, color: Int, part: Float) {
        if (what[0].isLetter() && what[0].isLowerCase()) { Look.icon(c, what, x, y, 52f, color, part); return }
        mark.color = Look.fade(color, part); wire.color = mark.color; mark.textSize = if (what.length > 3) 21f else 25f
        if (what[0].isDigit() && ':' !in what) { c.drawCircle(x, y, 23f, wire) } else { val w = when (what) { "1:1" -> 23f; "4:3" -> 27f; else -> 31f }; c.drawRoundRect(x - w, y - if (what == "1:1") 23f else 19f, x + w, y + if (what == "1:1") 23f else 19f, 4f, 4f, wire) }
        c.drawText(what, x, y + mark.textSize * .36f, mark)
    }

    // ---- Touch

    private var pressed = NONE; private var keys = false; private var x0 = 0f; private var pull = 0f; private var drags = false
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val p = front ?: return true
        keys = false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; drags = false; pull = 0f
                pressed = when { e.x < 720f - WIDE -> OUT; p.name != null && e.y >= 624f -> BACK; p.bar && e.y >= 619f -> BAR; else -> p.at(e.y).let { if (it < 0) OUT else it } }
            }
            MotionEvent.ACTION_MOVE -> { if (!drags && e.x - x0 > 25f) { drags = true; pressed = NONE; x0 = e.x }; if (drags) pull = (e.x - x0).coerceAtLeast(0f) }
            MotionEvent.ACTION_UP -> {
                val n = pressed; pressed = NONE
                when {
                    drags -> if (pull > WIDE / 2) { p.shown.set(1f - pull / WIDE); back() } else settle(pull)
                    n == OUT -> back(); n == BACK -> back()
                    n == BAR -> mode(((e.x - 720f + WIDE) / (WIDE / Wish.MODE.values.size)).toInt().coerceIn(Wish.MODE.values.indices))
                    n >= 0 && p.at(e.y) == n -> {
                        // The icons at the right choose a value. The rest of the row moves to the next one.
                        val x = e.x - 720f + WIDE; val r = p.rows.getOrNull(n)
                        choose(p, n, if (r?.kind == Kind.ROW && x > 271f) ((x - 271f) / 88f).toInt().coerceIn(r.of!!.values.indices) else -1)
                    }
                }
                drags = false
            }
            MotionEvent.ACTION_CANCEL -> { pressed = NONE; settle(pull); drags = false }
        }
        invalidate(); return true
    }
    private fun settle(from: Float) { if (from == 0f) return; lateinit var g: Glide; g = Glide(from) { pull = g.at; invalidate() }; g.go(0f, 200f, ease = Swipe::outCubic) }

    // ---- Keys

    fun key(code: Int, e: KeyEvent): Boolean {
        val p = front ?: return false
        val first = !keys; keys = true; invalidate()
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> step(p, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (!first) step(p, 1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val by = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (p.lit == p.count) p.spot = (p.spot + by).coerceIn(Wish.MODE.values.indices)
                else p.rows.getOrNull(p.lit)?.let { r -> if (r.kind == Kind.ROW && r.on) { val v = a.wish[r.of!!] + by; if (v in r.of.values.indices) a.choose(r.of, v, false) } }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) { if (p.lit == p.count) mode(p.spot) else choose(p, p.lit) }
            KeyEvent.KEYCODE_MENU -> if (e.repeatCount == 0) close()
            else -> {
                val ch = e.unicodeChar.toChar().uppercase()
                val n = p.rows.indexOfFirst { it.of?.letter == ch }
                if (n >= 0 && e.repeatCount == 0) { p.lit = n; choose(p, n) } else return false
            }
        }
        return true
    }
    private fun step(p: Panel, by: Int) { var n = p.lit + by; while (n in 0 until p.count && p.rows.getOrNull(n)?.on == false) n += by; if (n in 0..(if (p.bar) p.count else p.count - 1)) p.lit = n }

    private companion object { const val WIDE = 543f; const val NONE = -1; const val OUT = -2; const val BACK = -3; const val BAR = -4; const val BAND = 0xFF282828.toInt(); const val RULE = 0xFF2E2E2E.toInt() }
}
