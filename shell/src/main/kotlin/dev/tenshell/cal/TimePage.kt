package dev.tenshell.cal

import android.content.Context
import android.graphics.Canvas
import dev.tenshell.kit.Amount
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Drop
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.Gap
import dev.tenshell.kit.Part
import dev.tenshell.mail.Switch
import dev.tenshell.ui.Look
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/** When an event takes place and how it repeats. Changes apply at once. */
class TimePage(context: Context, private var d: Draft, private val id: Long?, private val once: Boolean, private val got: (Draft) -> Unit) : FormPage(context) {
    override val name get() = Words.full(d.from.toLocalDate())
    override val plain get() = true
    override fun save() {}
    private var near = listOf<Ev>(); private var of: LocalDate? = null
    /** The times to return to when All Day is turned off. */
    private var timed = if (d.all) LocalTime.of(9, 0) to 60L else d.from.toLocalTime() to Duration.between(d.from, d.to).toMinutes()
    private val rule get() = d.rule
    private val day get() = d.from.toLocalDate()

    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() } } }

    private val strip = Strip({ d }, { a, b -> set(d.copy(from = a, to = b)) }, { near })
    private val starts = moment("Event Starts", { d.all }, { d.from }) { set(d.copy(from = it, to = it.plusSeconds(Duration.between(d.from, d.to).seconds))) }
    private val ends = moment("Event Ends", { d.all }, { if (d.all) d.to.minusDays(1) else d.to }, { d.from }) { set(d.copy(to = maxOf(if (d.all) it.plusDays(1) else it, if (d.all) d.from.plusDays(1) else d.from))) }
    private val spans get() = (SPANS + Duration.between(d.from, d.to).toMinutes()).distinct().sorted()
    private val length = Drop("Duration", { spans.map(Words::span) }, { spans.indexOf(Duration.between(d.from, d.to).toMinutes()) }) { set(d.copy(to = d.from.plusMinutes(spans[it]))) }
    private val whole = Switch("All Day", d.all) { on ->
        if (d.remind == usual(!on)) d = d.copy(remind = usual(on))
        if (on) { timed = d.from.toLocalTime() to Duration.between(d.from, d.to).toMinutes(); val last = d.to.minusSeconds(1).toLocalDate().coerceAtLeast(day); set(d.copy(all = true, from = day.atStartOfDay(), to = last.plusDays(1).atStartOfDay())) }
        else set(d.copy(all = false, from = day.atTime(timed.first), to = d.to.toLocalDate().minusDays(1).atTime(timed.first).plusMinutes(timed.second)))
        strip.rest(); lay()
    }
    private val repeats = Drop("Repeats", { Rule.names(day) }, { rule?.named(day) ?: 0 }) { n -> if (n != (rule?.named(day) ?: 0)) { set(d.copy(rule = Rule.of(n, day)?.let { r -> rule?.let { r.copy(count = it.count, until = it.until) } ?: r })); lay() } }
    private val unit = Drop("Unit", { UNITS }, { rule?.unit ?: 1 }) { n -> change(Rule(n, rule?.every ?: 1, if (n == 1) setOf(day.dayOfWeek) else emptySet(), count = rule?.count ?: 0, until = rule?.until)); lay() }
    private val days = Days(Words.first(day), { rule?.days?.ifEmpty { setOf(day.dayOfWeek) } ?: emptySet() }) { rule?.copy(days = it)?.let(::change) }
    private val on get() = listOf("Day ${day.dayOfMonth}", Rule.PLACES[Rule.placeOf(day) - 1].replaceFirstChar { it.uppercase() } + " " + Words.weekday(day))
    private val month = Drop("On", { on }, { if ((rule?.place ?: 0) == 0) 0 else 1 }) { n -> rule?.copy(place = if (n == 0) 0 else Rule.placeOf(day), weekday = if (n == 0) null else day.dayOfWeek)?.let(::change) }
    private val finish = Drop("Repetition Ends", { ENDS }, { rule?.let { if (it.until != null) 2 else if (it.count > 0) 1 else 0 } ?: 0 }) { n -> rule?.copy(count = if (n == 1) 10 else 0, until = if (n == 2) day.plusMonths(1) else null)?.let(::change); lay() }
    private val until = moment("Until", { true }, { (rule?.until ?: day).atStartOfDay() }) { t -> rule?.copy(until = maxOf(t.toLocalDate(), day))?.let(::change) }

    private fun change(r: Rule) = set(d.copy(rule = r))
    private fun set(to: Draft) {
        val was = d; d = to
        // A rule for a weekday or a week of the month moves with the date.
        val r = d.rule; if (r != null && r.raw == null && was.from.toLocalDate() != day) { val n = r.named(was.from.toLocalDate())
            d = d.copy(rule = if (r.unit == 1 && r.days.size == 1) r.copy(days = setOf(day.dayOfWeek)) else if (r.place != 0 && n == Rule.CUSTOM) r.copy(place = Rule.placeOf(day), weekday = day.dayOfWeek) else r) }
        got(d); look(); invalidate()
    }
    private fun look() {
        if (of == day) return
        of = day; val at = day
        Desk.work.execute { val l = try { Diary.between(context, at.minusDays(1), at.plusDays(1)).filter { it.id != id } } catch (e: Exception) { emptyList() }; post { if (of == at) { near = l; invalidate() } } }
    }
    private var up = false
    override fun came() { if (!up) { up = true; lay(); look() } }
    private fun lay() {
        parts.clear(); parts += strip; parts += Gap(20f); parts += starts; parts += ends; if (!d.all) parts += length
        parts += whole; parts += Gap(20f)
        if (!once) {
            parts += repeats; val r = d.rule
            if (r != null && r.raw == null) {
                if (r.named(day) == Rule.CUSTOM) { parts += Amount(context, "Every", r.every) { rule?.copy(every = it)?.let(::change) }; parts += unit; if (r.unit == 1) parts += days; if (r.unit == 2) parts += month }
                parts += finish; if (r.count > 0) parts += Amount(context, "Number of Times", r.count) { rule?.copy(count = it)?.let(::change) }; if (r.until != null) parts += until
            }
        }
        parts += Gap(20f); parts += Zone(); arrange()
    }
    override fun onInterceptTouchEvent(e: android.view.MotionEvent): Boolean { if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) strip.rest(); return super.onInterceptTouchEvent(e) }
    private inner class Zone : Part() {
        override val tall = 60f
        override fun draw(c: Canvas, y: Float) { if (d.all) return; val z = java.util.TimeZone.getTimeZone(d.zone); ink.color = colors.second; c.drawText("${z.getDisplayName(z.inDaylightTime(java.util.Date()), java.util.TimeZone.LONG)} (${z.toZoneId().rules.getOffset(java.time.Instant.now()).id.let { if (it == "Z") "GMT" else "GMT$it" }})", 25f, y + 30f, ink) }
    }
    private companion object { val SPANS = listOf(0L, 15, 30, 45, 60, 90, 120, 150, 180, 240, 300); val UNITS = listOf("Days", "Weeks", "Months", "Years"); val ENDS = listOf("Never", "After a Number of Times", "On a Date"); val ink = Look.text(24f, Look.regular, 0) }
}
