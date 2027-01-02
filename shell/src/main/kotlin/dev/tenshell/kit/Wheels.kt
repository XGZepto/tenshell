package dev.tenshell.kit

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent
import dev.tenshell.ui.Look

/**
 * Picker wheels side by side, 240 px tall. [word] gives the text [off] rows from the chosen one
 * in a column, with a small note for the chosen row. [able] is false for a grey row.
 */
class Wheels(private val wide: Float, private val word: (col: Int, off: Int) -> Pair<String, String>, private val able: (Int, Int) -> Boolean = { _, _ -> true }, val cols: Int = 3, private val turned: (col: Int, by: Int) -> Unit) {
    private val each = wide / cols
    private val wheels = Array(cols) { Wheel() }
    private var held = 0
    /** The wheel the trackpad turns, or -1. */
    var inside = -1
    fun grab(x: Float) { held = (x / each).toInt().coerceIn(0, cols - 1); wheels[held].grab() }
    fun drag(by: Float) = wheels[held].drag(by) { turned(held, it) }
    /** [speed] is in px per second. */
    fun let(speed: Float) = wheels[held].let(speed / 1000f)
    fun by(n: Int, rows: Int) = wheels[n].by(rows)
    /** A tap at [y] on the held wheel brings that row to the middle. */
    fun tap(y: Float) { val r = (y / 80f).toInt() - 1; if (r != 0) wheels[held].by(r) else wheels[held].let(0f) }
    fun step(now: Long): Boolean { var more = false; for ((n, w) in wheels.withIndex()) more = w.step(now) { turned(n, it) } || more; return more }
    fun key(code: Int): Boolean = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> { by(inside, -1); true }
        KeyEvent.KEYCODE_DPAD_DOWN -> { by(inside, 1); true }
        else -> false
    }

    /** [bright] is for the page or dialog below it. [lit] is the wheel with trackpad focus. */
    fun draw(c: Canvas, x0: Float, top: Float, bright: Boolean, lit: Int, grey: Boolean = true) {
        for (n in 0 until cols) {
            val x = x0 + each * n; val w = wheels[n]; val inUse = inside == n || w.moving || lit == n
            p.color = if (!grey) Color.WHITE else if (bright) 0xFFF3F3F3.toInt() else 0xFF191919.toInt(); c.drawRect(x, top, x + each, top + 240f, p)
            p.color = if (inUse) Look.FOCUS else if (!grey) Color.WHITE else if (bright) 0xFFFAFAFA.toInt() else 0xFF0F0F0F.toInt(); c.drawRect(x, top + 80f, x + each, top + 160f, p)
            for (i in -2..2) {
                val mid = top + 120f + i * 80f - w.at; if (mid < top - 40f || mid > top + 280f) continue
                val on = mid > top + 80f && mid < top + 160f; val (t, all) = word(n, i); val note = if (on) all else ""
                number.color = if (on && inUse) Color.WHITE else if (!able(n, i)) 0xFF969696.toInt() else if (bright) 0xFF262626.toInt() else 0xFFFAFAFA.toInt()
                c.drawText(t, x + each / 2, mid + if (note.isEmpty()) 10f else 0f, number)
                if (note.isNotEmpty()) { small.color = if (inUse) 0xD0FFFFFF.toInt() else if (bright) 0xFF646464.toInt() else 0xFF969696.toInt(); c.drawText(note, x + each / 2, mid + 25f, small) }
            }
            if (n > 0) { p.color = if (bright) 0xFFCCCCCC.toInt() else 0xFF3C3C3C.toInt(); for (r in 0..2) c.drawRect(x - 1f, top + r * 80f + 20f, x + 1f, top + r * 80f + 60f, p) }
        }
        p.color = Look.ACCENT; c.drawRect(x0, top + 78f, x0 + wide, top + 80f, p); c.drawRect(x0, top + 160f, x0 + wide, top + 162f, p)
    }
    private companion object { val p = Paint(Paint.ANTI_ALIAS_FLAG); val number = Look.text(28f, Look.regular, 0, Paint.Align.CENTER); val small = Look.text(19f, Look.regular, 0, Paint.Align.CENTER) }
}

/** Month, day and year wheels over a date. */
fun dateWheels(wide: Float, get: () -> java.time.LocalDate, set: (java.time.LocalDate) -> Unit): Wheels {
    fun moved(n: Int, by: Int) = get().let { d -> when (n) { 0 -> d.plusMonths(by.toLong()); 1 -> d.withDayOfMonth((d.dayOfMonth - 1 + by).mod(d.lengthOfMonth()) + 1); else -> d.plusYears(by.toLong()) } }
    return Wheels(wide, { n, i -> moved(n, i).let { d -> when (n) { 0 -> "${d.monthValue}" to d.format(java.time.format.DateTimeFormatter.ofPattern("MMMM")); 1 -> "${d.dayOfMonth}" to d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE")); else -> "${d.year}" to "" } } }) { n, by -> set(moved(n, by)) }
}
