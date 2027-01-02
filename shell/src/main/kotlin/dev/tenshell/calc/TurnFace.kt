package dev.tenshell.calc

import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import dev.tenshell.kit.Act
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Held
import dev.tenshell.ui.Look
import kotlin.math.abs
import kotlin.math.roundToInt

/** The converter: a number, its converted value, and three wheels for the kind of unit and the two units. */
class TurnFace(page: CalcPage) : Face(page) {
    private inner class Wheel(var at: Int) { val spot = Glide(at.toFloat()) { page.invalidate() }; fun to(n: Int, ms: Float = 300f) { at = n; spot.go(n.toFloat(), ms) }; fun put(n: Int) { at = n; spot.set(n.toFloat()) } }

    private val sum = Sum(page.point)
    private val box = Box(page, 16f, 136f, 272f, Regex("-?\\d{0,10}(\\.\\d*)?"), page.kept.getString("amount", "") ?: "")
    private val kind = Wheel(page.kept.getInt("kind", 5).coerceIn(Units.all.indices))
    private val units get() = Units.all[kind.at].units
    private val from = Wheel(page.kept.getInt("from", 0).coerceIn(units.indices)); private val into = Wheel(page.kept.getInt("into", 1).coerceIn(units.indices))
    private val wheels = listOf(kind, from, into)
    /** 0 the field, 1 swap, 2 to 4 the wheels. */
    private var on = 0
    override fun save(e: SharedPreferences.Editor) { e.putString("amount", box.text).putInt("kind", kind.at).putInt("from", from.at).putInt("into", into.at) }

    private val value get() = box.text.toDoubleOrNull()?.let { sum.write(Units.convert(it, units[from.at], units[into.at])) } ?: ""
    private fun swap() { val a = from.at; from.to(into.at); into.to(a); page.click() }
    private fun chosen(n: Int, to: Int) { if (n == 0 && to != kind.at) { kind.to(to); from.put(0); into.put(1) } else wheels[n].to(to) }

    private val words = Look.text(28f, Look.regular, 0, Paint.Align.CENTER)
    private val sign = Look.text(30f, Look.regular, 0xFF9E9E9E.toInt(), Paint.Align.RIGHT)
    private val out = Look.text(36f, Look.regular, 0xFFFAFAFA.toInt())
    private val hint = Look.text(30f, Look.lightItalic, 0xFF8C8C8C.toInt())

    override fun draw(c: Canvas) {
        box.draw(c, on == 0)
        p.color = if (on == 1) Look.FOCUS else if (swapping) 0xFF484848.toInt() else 0xFF282828.toInt(); c.drawRoundRect(308f, 136f, 412f, 204f, 4f, 4f, p); Look.icon(c, "arrows-left-right", 360f, 170f, 44f, Color.WHITE)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = 0xFF262626.toInt(); c.drawRoundRect(433.5f, 137.5f, 702.5f, 202.5f, 4f, 4f, p); p.style = Paint.Style.FILL
        val v = value
        if (v.isEmpty()) c.drawText("Converted Value", 448f, 181f, hint) else { out.textSize = 36f; val w = out.measureText(v); if (w > 240f) out.textSize = 36f * 240f / w; c.drawText(v, 448f, 183f, out) }
        c.drawText(units[from.at].sign, 288f, 240f, sign); c.drawText(units[into.at].sign, 704f, 240f, sign)
        p.color = 0xFF262626.toInt(); c.drawRect(0f, MID - 40f, 720f, MID + 40f, p)
        if (on >= 2) { p.color = Look.FOCUS; c.drawRect((on - 2) * 240f, MID - 40f, (on - 1) * 240f, MID + 40f, p) }
        c.save(); c.clipRect(0f, MID - 200f, 720f, MID + 200f)
        for ((n, w) in wheels.withIndex()) {
            val names = if (n == 0) Units.all.map { it.name } else units.map { it.name }
            for (i in names.indices) {
                val y = MID + (i - w.spot.at) * 80f; if (abs(y - MID) > 240f) continue
                words.color = Look.mix(0xFFFFFFFF.toInt(), 0xFF8C8C8C.toInt(), (abs(y - MID) / 50f).coerceIn(0f, 1f))
                val lines = split(names[i]); for ((l, t) in lines.withIndex()) c.drawText(t, n * 240f + 120f, y + 10f + (l - (lines.size - 1) / 2f) * 31f, words)
            }
        }
        c.restore()
    }

    /** A long name takes two lines. */
    private fun split(s: String): List<String> {
        if (words.measureText(s) <= 228f) return listOf(s)
        val at = s.indices.filter { s[it] == ' ' && words.measureText(s, 0, it) <= 228f }.maxOrNull() ?: return listOf(Look.short(s, words, 228f).toString())
        return listOf(s.take(at), Look.short(s.drop(at + 1), words, 228f).toString())
    }

    // ---- Touch

    private var swapping = false; private var held = -1; private var moved = false
    private var y0 = 0f; private var spot0 = 0f
    private val speed = VelocityTracker.obtain()
    private fun size(n: Int) = if (n == 0) Units.all.size else units.size

    override fun touch(e: MotionEvent) {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear(); speed.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = -1; on = 0; swapping = e.y < 214f && e.x in 300f..420f; moved = false
                if (e.y > MID - 200f) { held = (e.x / 240f).toInt().coerceIn(0, 2); val s = wheels[held].spot; moved = s.moving; s.stop(); y0 = e.y; spot0 = s.at }
            }
            MotionEvent.ACTION_MOVE -> if (held >= 0) {
                if (!moved && abs(e.y - y0) > 12f) { moved = true; y0 = e.y }
                // Past either end a wheel follows at a third of the speed.
                if (moved) { val to = spot0 - (e.y - y0) / 80f; val end = size(held) - 1f; wheels[held].spot.set(if (to < 0) to / 3 else if (to > end) end + (to - end) / 3 else to) }
            } else if (swapping && (e.y > 230f || e.x !in 280f..440f)) swapping = false
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (swapping) { swapping = false; if (e.actionMasked == MotionEvent.ACTION_UP) swap() }
                val n = held; held = -1; if (n < 0) return
                speed.computeCurrentVelocity(1000); val s = wheels[n].spot
                val to = if (moved) s.at - speed.yVelocity / 80f * .22f else s.at + ((e.y - MID) / 80f).roundToInt()
                chosen(n, to.roundToInt().coerceIn(0, size(n) - 1)); if (moved && abs(speed.yVelocity) > 800f) wheels[n].to(wheels[n].at, 600f)
            }
        }
    }
    override fun enter() { on = 0 }

    override fun key(code: Int, e: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val by = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                if (on < 2) { if (by > 0) on = if (on == 0) 2 else 3 else page.toTitle() }
                else { val n = on - 2; val to = wheels[n].at + by; if (to < 0) on = 0 else chosen(n, to.coerceAtMost(size(n) - 1)) }
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> on = when (on) { 0, 1, 2 -> 0; else -> on - 1 }
            KeyEvent.KEYCODE_DPAD_RIGHT -> on = if (on == 0) 1 else (on + 1).coerceIn(2, 4).let { if (on == 1) 1 else it }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) { if (on == 1) swap() else if (on >= 2) on = 0 }
            else -> { if (!box.key(code, e)) return false; on = 0 }
        }
        return true
    }

    override fun acts() = listOf(Act("Copy Value", "copy", on = value.isNotEmpty()) { page.copy(value) }, Act("Paste", "clipboard-text", on = page.pastes) { Sum.number(page.pasted)?.let { box.put(java.math.BigDecimal(it.toString()).stripTrailingZeros().toPlainString()) }; page.invalidate() },
        Act("Swap Units", "arrows-left-right") { swap() }, Act("Clear", "trash", on = box.text.isNotEmpty(), last = true) { box.put(""); page.invalidate() })
    override fun held(x: Float, y: Float): Held? = if (y in 136f..204f && value.isNotEmpty() && (x < 300f || x > 420f)) Held(value, units[into.at].name, acts().take(2)) else null

    private companion object { const val MID = 472f }
}
