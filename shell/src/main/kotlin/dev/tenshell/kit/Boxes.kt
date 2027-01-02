package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.InputType
import android.view.KeyEvent
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import kotlin.math.max

private const val X0 = 25f; private const val X1 = 695f
private val label = Look.text(27.5f, Look.semibold, 0); private val value = Look.text(27.2f, Look.regular, 0, Paint.Align.RIGHT)

/** A box with its name at the left and its value at the right. It opens below. */
abstract class Box(private val words: String) : Part() {
    protected val drop: Glide = Glide { form.arrange() }
    val open get() = drop.to > 0f
    protected abstract val deep: Float
    protected abstract val now: String
    override val tall get() = 81f + deep * drop.at
    override val stops: List<Stop> get() = listOf(Stop(X0, X1, 0f, 56f, key = this) { if (open) close() else { opens(); for (p in form.parts) if (p is Box && p !== this) p.close(); drop.go(1f, 150f) { form.reveal(this) } } })
    protected open fun opens() {}
    /** Shows the box open from the start. */
    fun out() { opens(); drop.set(1f) }
    open fun close() { if (open) drop.go(0f, 150f) }
    override fun draw(c: Canvas, y: Float) {
        form.plate(c, X0, y, X1, y + 56f, this, drop.at > 0f)
        val ink = if (drop.at > 0f || form.lights(this)) Color.WHITE else form.colors.text; val p = form.paint
        label.color = ink; c.drawText(words, 41f, y + 37f, label)
        value.color = ink; val t = Look.short(now, value, 590f - label.measureText(words)); c.drawText(t, 0, t.length, 642f, y + 37f, value)
        c.save(); c.rotate(180f * drop.at, 669f, y + 28f); p.color = ink; p.strokeWidth = 3f; p.strokeCap = Paint.Cap.ROUND; c.drawLine(658f, y + 23f, 669f, y + 34f, p); c.drawLine(669f, y + 34f, 680f, y + 23f, p); p.strokeCap = Paint.Cap.BUTT; c.restore()
        if (drop.at == 0f) return
        c.save(); c.clipRect(X0, y + 56f, X1, y + 56f + deep * drop.at); inner(c, y + 56f); c.restore()
    }
    protected abstract fun inner(c: Canvas, y: Float)
}

/** A box that opens wheels below it. */
open class WheelBox(words: String, private val text: () -> String, private val get: () -> Wheels) : Box(words) {
    private val wheels get() = get.invoke()
    override val deep = 240f
    override val now get() = text()
    override val stops: List<Stop> get() = super.stops + if (drop.at == 1f) (0 until wheels.cols).flatMap { n -> val w = (X1 - X0) / wheels.cols; val x = X0 + w * n
        listOf(Stop(x, x + w, 136f, 216f, key = this to n) { wheels.inside = if (wheels.inside == n) -1 else n }, Stop(x, x + w, 56f, 136f, key = this to "up$n", finger = true) { wheels.by(n, -1) }, Stop(x, x + w, 216f, 296f, key = this to "down$n", finger = true) { wheels.by(n, 1) }) } else emptyList()
    override fun close() { wheels.inside = -1; super.close() }
    override fun grab(x: Float, y: Float): Boolean { if (!open || y < 56f || x < X0 || x > X1) return false; wheels.grab(x - X0); return true }
    override fun drag(by: Float) { wheels.drag(by); form.invalidate() }
    override fun let(speed: Float) { wheels.let(speed); form.invalidate() }
    override fun step(now: Long) = wheels.step(now)
    override fun key(code: Int, stop: Stop): Boolean {
        val n = (stop.key as? Pair<*, *>)?.second as? Int ?: return false
        if (wheels.inside != n) return false
        if (!wheels.key(code)) { wheels.inside = -1; return false }
        form.invalidate(); return true
    }
    override fun inner(c: Canvas, y: Float) = wheels.draw(c, X0, y, form.colors.bright, (0 until wheels.cols).firstOrNull { form.lights(this to it) } ?: -1)
    companion object { const val WIDE = X1 - X0 }
}

/** A list to choose from, three rows tall. */
class Drop(words: String, private val list: () -> List<String>, private val at: () -> Int, private val picked: (Int) -> Unit) : Box(words) {
    private val room get() = minOf(list().size, 3) * ROW
    private val slide = Scroll()
    override val deep get() = room
    override val now get() = list().getOrElse(at()) { "" }
    override fun opens() { slide.end = max(0f, list().size * ROW - room); slide.to((at() - 1) * ROW); form.pagesFocus(this) }
    override val stops: List<Stop> get() = super.stops + if (open) list().indices.map { n -> Stop(X0, X1, 56f + n * ROW - slide.at, 56f + ROW + n * ROW - slide.at, key = this to n) { picked(n); form.invalidate(); form.postDelayed({ close(); form.stand(this) }, 200) } }.filter { it.y1 > 56f && it.y0 < 56f + room } else emptyList()
    override fun grab(x: Float, y: Float) = open && slide.end > 0f && y > 56f
    override fun drag(by: Float) { slide.drag(by); form.invalidate() }
    override fun let(speed: Float) { slide.release(-speed, System.nanoTime()); form.invalidate() }
    override fun step(now: Long) = slide.step(now)
    override fun key(code: Int, stop: Stop): Boolean {
        if (!open) return false
        val n = if (stop.key === this) -1 else (stop.key as? Pair<*, *>)?.second as? Int ?: return false
        val to = when (code) { KeyEvent.KEYCODE_DPAD_UP -> n - 1; KeyEvent.KEYCODE_DPAD_DOWN -> n + 1; else -> return true }
        if (n < 0 && to < 0) return false
        if (to in list().indices) { if (to * ROW < slide.at) slide.to(to * ROW) else if (to * ROW + ROW > slide.at + room) slide.to(to * ROW + ROW - room); form.pagesFocus(this to to) } else if (to < 0) form.pagesFocus(this) else return false
        form.invalidate(); return true
    }
    override fun inner(c: Canvas, y: Float) {
        val p = form.paint; val bright = form.colors.bright
        for ((n, w) in list().withIndex()) {
            val top = y + n * ROW - slide.at; val on = form.lights(this to n)
            p.color = if (on) Look.FOCUS else if (bright) 0xFFF3F3F3.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(X0, top, X1, top + ROW, p)
            if (form.presses(this to n)) { p.color = form.press; c.drawRect(X0, top, X1, top + ROW, p) }
            p.color = form.colors.rule; c.drawRect(X0, top + ROW - 2f, X1, top + ROW, p)
            row.color = if (on) Color.WHITE else form.colors.text; val s = Look.short(w, row, 560f); c.drawText(s, 0, s.length, 41f, top + 49f, row)
            if (n == at()) Look.icon(c, "check-bold", 662f, top + 40f, 36f, if (on) Color.WHITE else Look.ACCENT)
        }
    }
    private companion object { const val ROW = 80f; val row = Look.text(27.8f, Look.regular, 0) }
}

/** A number to type, after its name. */
class Amount(context: Context, private val words: String, start: Int, private val got: (Int) -> Unit) : Part() {
    val field: Field = Field(context, "", 27.8f) { t -> t.trim().toIntOrNull()?.takeIf { it in 1..999 }?.let(got) }.apply { inputType = InputType.TYPE_CLASS_NUMBER; fill("$start"); filters = arrayOf(android.text.InputFilter.LengthFilter(3)) }
    override val tall = 81f
    override val stops = listOf(Stop(495f, X1, 0f, 56f, field, field, pad = 20f))
    override fun draw(c: Canvas, y: Float) { label.color = form.colors.text; c.drawText(words, 41f, y + 37f, label); form.well(c, 495f, y, X1, y + 56f); form.paint.color = if (field.isFocused) Look.ACCENT else form.colors.bandRule; c.drawRect(495f, y + 54f, X1, y + 56f, form.paint) }
}

