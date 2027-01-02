package dev.tenshell.cal

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.KeyEvent
import dev.tenshell.kit.WheelBox
import dev.tenshell.kit.dateWheels
import dev.tenshell.kit.Part
import dev.tenshell.kit.Stop
import dev.tenshell.kit.Wheels
import dev.tenshell.ui.Look
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

private const val X0 = 25f; private const val X1 = 695f

/** A date and time. Its wheels are the day, the hour and the minute, or the month, day and year for a date alone. */
fun moment(words: String, dates: () -> Boolean, get: () -> LocalDateTime, least: () -> LocalDateTime = { LocalDateTime.MIN }, set: (LocalDateTime) -> Unit): WheelBox {
    fun at(n: Int, i: Int): LocalDateTime = get().let { t -> if (i == 0) t else when (n) { 0 -> t.plusDays(i.toLong()); 1 -> t.withHour((t.hour + i).mod(24)); else -> t.withMinute(((if (i > 0) t.minute / 5 else (t.minute + 4) / 5) * 5 + i * 5).mod(60)) } }
    val days = dateWheels(WheelBox.WIDE, { get().toLocalDate() }) { set(it.atTime(get().toLocalTime())) }
    val times = Wheels(WheelBox.WIDE, { n, i -> at(n, i).let { t -> when (n) { 0 -> Words.short(t.toLocalDate()) to Words.weekday(t.toLocalDate()); 1 -> if (Words.day24) "%02d".format(t.hour) to "" else "${(t.hour + 11) % 12 + 1}" to if (t.hour < 12) "AM" else "PM"; else -> "%02d".format(t.minute) to "" } } },
        { n, i -> n != 0 || at(n, i).toLocalDate() >= least().toLocalDate() }) { n, by -> set(at(n, by)) }
    lateinit var box: WheelBox
    box = WheelBox(words, { if (box.open) "" else Words.box(get(), dates()) }) { if (dates()) days else times }
    return box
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
