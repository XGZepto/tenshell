package dev.tenshell.cal

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.InputType
import android.view.KeyEvent
import dev.tenshell.kit.Field
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Part
import dev.tenshell.kit.Stop
import dev.tenshell.kit.Wheels
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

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

/** A date and time. Its wheels are the day, the hour and the minute, or the month, day and year for a date alone. */
class Moment(words: String, private val dates: () -> Boolean, private val get: () -> LocalDateTime, private val least: () -> LocalDateTime = { LocalDateTime.MIN }, private val set: (LocalDateTime) -> Unit) : Box(words) {
    private val days = dev.tenshell.kit.dateWheels(X1 - X0, { get().toLocalDate() }) { set(it.atTime(get().toLocalTime())) }
    private val times = Wheels(X1 - X0, { n, i -> at(n, i).let { t -> when (n) { 0 -> Words.short(t.toLocalDate()) to Words.weekday(t.toLocalDate()); 1 -> if (Words.day24) "%02d".format(t.hour) to "" else "${(t.hour + 11) % 12 + 1}" to if (t.hour < 12) "AM" else "PM"; else -> "%02d".format(t.minute) to "" } } },
        { n, i -> n != 0 || at(n, i).toLocalDate() >= least().toLocalDate() }) { n, by -> set(at(n, by)) }
    private val wheels get() = if (dates()) days else times
    private fun at(n: Int, i: Int): LocalDateTime = get().let { t -> if (i == 0) t else when (n) { 0 -> t.plusDays(i.toLong()); 1 -> t.withHour((t.hour + i).mod(24)); else -> t.withMinute(((if (i > 0) t.minute / 5 else (t.minute + 4) / 5) * 5 + i * 5).mod(60)) } }
    override val deep = 240f
    override val now get() = if (open) "" else Words.box(get(), dates())
    override val stops: List<Stop> get() = super.stops + if (drop.at == 1f) (0..2).flatMap { n -> val w = (X1 - X0) / 3; val x = X0 + w * n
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
    override fun inner(c: Canvas, y: Float) = wheels.draw(c, X0, y, form.colors.bright, (0..2).firstOrNull { form.lights(this to it) } ?: -1)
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

/** The seven days of a week, each on or off. */
class Days(private val first: LocalDate, private val get: () -> Set<DayOfWeek>, private val set: (Set<DayOfWeek>) -> Unit) : Part() {
    override val tall = 105f
    private val days = (0..6L).map { first.plusDays(it).dayOfWeek }
    private val each = (X1 - X0) / 7
    override val stops = days.mapIndexed { n, d -> Stop(X0 + each * n, X0 + each * (n + 1), 0f, 80f, key = this to d) { val now = get(); val to = if (d in now) now - d else now + d; if (to.isNotEmpty()) set(to); form.invalidate() } }
    override fun draw(c: Canvas, y: Float) {
        val p = form.paint
        for ((n, d) in days.withIndex()) {
            val x = X0 + each * n; val on = d in get(); val lit = form.lights(this to d)
            p.color = if (lit) Look.FOCUS else if (on) Look.ACCENT else if (form.colors.bright) 0xFFEFEFEF.toInt() else 0xFF282828.toInt(); c.drawRect(x + 1, y, x + each - 1, y + 80f, p)
            if (form.presses(this to d)) { p.color = form.press; c.drawRect(x + 1, y, x + each - 1, y + 80f, p) }
            if (lit && on) { p.color = Color.WHITE; c.drawRect(x + 9, y + 70f, x + each - 9, y + 73f, p) }
            ink.color = if (on || lit) Color.WHITE else form.colors.text; c.drawText(d.getDisplayName(TextStyle.SHORT, Locale.getDefault()), x + each / 2, y + 49f, ink)
        }
    }
    private companion object { val ink = Look.text(25f, Look.semibold, 0, Paint.Align.CENTER) }
}

/**
 * The event on a strip of hours. The strip slides under the event to move it, and either end can be
 * dragged on its own, in steps of 5 minutes. An all day event shows on a week of days.
 */
class Strip(private val get: () -> Draft, private val set: (LocalDateTime, LocalDateTime) -> Unit, private val others: () -> List<Ev>) : Part() {
    override val tall = 190f
    private val zero get() = get().let { d -> d.from.plusSeconds(Duration.between(d.from, d.to).seconds / 2) }
    /** What the finger has: 0 the strip, 1 the start, 2 the end. */
    private var held = 0
    private var left = 0f
    private var base: LocalDateTime? = null
    private var from: LocalDateTime? = null; private var to: LocalDateTime? = null
    /** The time at the left edge. It stands still while an end is dragged. */
    private val edge: LocalDateTime get() = base ?: zero.minusMinutes(240)
    private fun x(t: LocalDateTime) = Duration.between(edge, t).seconds / 3600f * HOUR
    override fun side(x: Float, y: Float): Boolean {
        val d = get(); if (d.all || y < 45f) return false
        val a = x(d.from); val b = x(d.to); held = if (y > 100f && kotlin.math.abs(x - b) < 36f && (b - a > 40 || x >= b)) 2 else if (y > 100f && kotlin.math.abs(x - a) < 36f) 1 else 0
        left = 0f; from = d.from; to = d.to; base = if (held == 0) null else edge; return true
    }
    override fun slid(by: Float) {
        left += by; val steps = (left / HOUR * 12).roundToInt() * 5L; val a = from ?: return; val b = to ?: return
        when (held) { 0 -> set(a.minusMinutes(steps), b.minusMinutes(steps)); 1 -> set(minOf(a.plusMinutes(steps), b), b); else -> set(a, maxOf(b.plusMinutes(steps), a)) }
        form.invalidate()
    }
    fun rest() { base = null }
    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; val d = get(); val bright = form.colors.bright
        head.color = Look.ACCENT; c.drawText(Words.whole(d.from, d.to, d.all).let { if (d.all) "${it.first}, ${it.second}" else it.first }.let { Look.short(it, head, 680f).toString() }, 360f, y + 29f, head)
        val a0 = y + 41f; val a1 = y + 97f; val a2 = y + 150f
        fun rules() { p.color = form.colors.rule; for (r in listOf(a0, a1, a2)) c.drawRect(0f, r, 720f, r + 2f, p) }
        if (d.all) {
            val w = Words.first(d.from.toLocalDate()); val last = d.to.toLocalDate().minusDays(1)
            for (n in 0..6) {
                val day = w.plusDays(n.toLong()); val x = 720f / 7 * n; val on = day >= d.from.toLocalDate() && day <= last
                if (on) { p.color = Look.ACCENT; c.drawRect(x, a0, x + 720f / 7, a2, p) }
                hour.color = if (on) Color.WHITE else form.colors.text; c.drawText(Words.day(day), x + 720f / 14, a0 + 38f, hour); c.drawText("${day.dayOfMonth}", x + 720f / 14, a1 + 36f, hour)
                p.color = form.colors.rule; c.drawRect(x, a0, x + 2f, a2, p)
            }
            rules(); return
        }
        val a = x(d.from); val b = x(d.to)
        p.color = Look.fade(Look.ACCENT, .12f); c.drawRect(a, a0, b, a2, p)
        for (e in others()) if (!e.whole) { val s = x(e.from); val t = x(e.to); if (t > 0 && s < 720) { p.color = Look.fade(e.colour, if (s < b && t > a) .8f else .4f); c.drawRect(s, a1 + 8f, max(t, s + 6), a2 - 6f, p) } }
        var h = edge.withMinute(0).withSecond(0); while (x(h) < 720f) {
            val x = x(h); p.color = form.colors.rule; c.drawRect(x, a0, x + 2f, a2, p)
            hour.color = if (h.toLocalDate() == d.from.toLocalDate()) form.colors.text else form.colors.second; c.drawText(Words.hour(h.hour), x, a0 + 38f, hour); h = h.plusHours(1)
        }
        rules()
        val now = x(LocalDateTime.now()); if (now in 0f..720f) { p.color = Look.ACCENT; c.drawRect(now - 1, a0, now + 1, a2, p); mark.rewind(); mark.moveTo(now - 7, a0); mark.lineTo(now + 7, a0); mark.lineTo(now, a0 + 9); mark.close(); c.drawPath(mark, p) }
        for ((n, x) in listOf(a, b).withIndex()) {
            p.color = Look.ACCENT; c.drawRect(if (n == 0) x else x - 6f, a1, if (n == 0) x + 6f else x, a2, p)
            p.color = if (bright) Color.WHITE else Color.BLACK; c.drawCircle(x, a2 + 2f, 19f, p); p.color = if (base != null && held == n + 1) Look.FOCUS else Look.ACCENT; c.drawCircle(x, a2 + 2f, 17f, p)
        }
    }
    private companion object { const val HOUR = 90f; val head = Look.text(28f, Look.bold, 0, Paint.Align.CENTER); val hour = Look.text(24f, Look.semibold, 0, Paint.Align.CENTER); val mark = Path() }
}
