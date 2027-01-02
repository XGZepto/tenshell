package dev.tenshell.cal

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.WeekFields
import java.util.Locale

/** Dates and times in words, in the forms the Calendar shows. */
object Words {
    /** Set from Android's 24 hour setting. */
    var day24 = false
    private val formats = HashMap<String, DateTimeFormatter>()
    private fun of(p: String) = formats.getOrPut(p + Locale.getDefault()) { DateTimeFormatter.ofPattern(p, Locale.getDefault()) }

    fun time(t: LocalTime): String = t.format(of(if (day24) "HH:mm" else "h:mm a")).uppercase()
    fun hour(h: Int): String = if (day24) "%02d:00".format(h) else "${(h + 11) % 12 + 1} ${if (h < 12) "AM" else "PM"}"
    fun date(d: LocalDate): String = d.format(of("MMMM d, yyyy"))
    fun full(d: LocalDate): String = d.format(of("EEEE, MMMM d, yyyy"))
    fun short(d: LocalDate): String = d.format(of("MMM d"))
    fun month(m: YearMonth): String = m.format(of("MMMM yyyy"))
    fun weekday(d: LocalDate): String = d.format(of("EEEE"))
    fun day(d: LocalDate): String = d.format(of("EEE"))
    fun box(t: LocalDateTime, all: Boolean) = t.format(of("M/d/yy")) + if (all) "" else " " + time(t.toLocalTime())
    fun week(d: LocalDate) = "Week ${d.get(WeekFields.of(Locale.getDefault()).weekOfWeekBasedYear())}"
    fun first(d: LocalDate): LocalDate = d.minusDays(((d.dayOfWeek.value - WeekFields.of(Locale.getDefault()).firstDayOfWeek.value + 7) % 7).toLong())
    fun weekOf(first: LocalDate): String { val last = first.plusDays(6); return if (first.year == last.year) "${short(first)} - ${short(last)}, ${last.year}" else "${short(first)}, ${first.year} - ${short(last)}, ${last.year}" }

    /** "1 hr", "1 hr 30 mins", "2 days". */
    fun long(d: Duration): String {
        val m = d.toMinutes(); val days = m / 1440; val h = m / 60 % 24; val r = m % 60
        return listOfNotNull(if (days > 0) "$days day${if (days > 1) "s" else ""}" else null, if (h > 0) "$h hr${if (h > 1) "s" else ""}" else null, if (r > 0 || m == 0L) "$r min${if (r == 1L) "" else "s"}" else null).joinToString(" ")
    }
    /** "1 Hour 30 Minutes", as in the Duration list. */
    fun span(m: Long): String = if (m == 0L) "None" else listOfNotNull(
        if (m >= 1440) "${m / 1440} Day${if (m >= 2880) "s" else ""}" else null, (m / 60 % 24).takeIf { it > 0 }?.let { "$it Hour${if (it > 1) "s" else ""}" }, (m % 60).takeIf { it > 0 }?.let { "$it Minute${if (it > 1) "s" else ""}" }).joinToString(" ")
    /** How long before the start a reminder comes, in minutes. */
    fun before(m: Int?, all: Boolean = false): String = when {
        m == null -> "No Reminder"; m == 0 -> "At Start"; all && m == 900 -> "9 AM the Day Before"
        m % 10080 == 0 -> "${m / 10080} Week${if (m > 10080) "s" else ""}"; else -> span(m.toLong())
    }

    /** The time line of an event and the date line under it. */
    fun whole(a: LocalDateTime, b: LocalDateTime, all: Boolean): Pair<String, String> {
        val d = a.toLocalDate(); val e = b.toLocalDate()
        if (all) { val last = if (e > d) e.minusDays(1) else d; return if (last == d) "All Day" to full(d) else "All Day (${last.toEpochDay() - d.toEpochDay() + 1} days)" to "${short(d)} - ${short(last)}, ${last.year}" }
        val long = long(Duration.between(a, b))
        return if (d == e || b == e.atStartOfDay() && e == d.plusDays(1)) "${time(a.toLocalTime())} - ${time(b.toLocalTime())} ($long)" to full(d)
        else "${time(a.toLocalTime())} - ${time(b.toLocalTime())} ($long)" to "${short(d)} - ${short(e)}, ${e.year}"
    }
}
