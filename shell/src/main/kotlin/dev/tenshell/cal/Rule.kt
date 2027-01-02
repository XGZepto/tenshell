package dev.tenshell.cal

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** How an event repeats. [unit] is 0 days, 1 weeks, 2 months, 3 years. */
data class Rule(
    val unit: Int, val every: Int = 1, val days: Set<DayOfWeek> = emptySet(),
    /** For months, the week of the month, 5 for the last. 0 repeats on the date. */
    val place: Int = 0, val weekday: DayOfWeek? = null,
    val count: Int = 0, val until: LocalDate? = null,
    /** Kept as it is when it says more than the fields above can. */
    val raw: String? = null,
) {
    /** The RRULE text. [zone] null is for an all day event. */
    fun text(zone: ZoneId?): String {
        if (raw != null) return raw
        val p = arrayListOf("FREQ=" + UNITS[unit])
        if (until != null) p += "UNTIL=" + if (zone == null) until.format(DAY) else until.atTime(23, 59, 59).atZone(zone).withZoneSameInstant(ZoneOffset.UTC).format(MOMENT)
        else if (count > 0) p += "COUNT=$count"
        if (every > 1) p += "INTERVAL=$every"
        if (unit == 1 && days.isNotEmpty()) p += "BYDAY=" + days.sorted().joinToString(",") { code(it) }
        if (unit == 2 && place != 0 && weekday != null) p += "BYDAY=" + (if (place == 5) "-1" else "$place") + code(weekday)
        return p.joinToString(";")
    }

    /** The entry in the Repeats list for an event on [day], an index into [names]. */
    fun named(day: LocalDate): Int {
        val w = day.dayOfWeek; val own = days.isEmpty() || days == setOf(w)
        return when {
            raw != null -> CUSTOM
            unit == 0 && every == 1 -> 1
            unit == 1 && every == 1 && days == WORK -> 2
            unit == 1 && every == 1 && own -> 3
            unit == 1 && every == 2 && own -> 4
            unit == 2 && every == 1 && place == 0 -> 5
            unit == 3 && every == 1 -> 6
            else -> CUSTOM
        }
    }

    /** "Repeats every two weeks on Monday, until January 3, 2027". */
    fun words(day: LocalDate): String {
        val n = every; val s = (if (days.isEmpty()) setOf(day.dayOfWeek) else days).sorted().joinToString(", ") { it.getDisplayName(TextStyle.FULL, Locale.getDefault()) }
        val how = when {
            raw != null -> return "Repeats"
            unit == 0 -> if (n == 1) "Repeats every day" else "Repeats every $n days"
            unit == 1 -> if (n == 1) "Repeats every week on $s" else "Repeats every $n weeks on $s"
            unit == 2 -> { val d = if (place == 0) "on day ${day.dayOfMonth}" else "on the ${PLACES[place - 1]} ${weekday!!.getDisplayName(TextStyle.FULL, Locale.getDefault())}"; if (n == 1) "Repeats every month $d" else "Repeats every $n months $d" }
            else -> if (n == 1) "Repeats every year" else "Repeats every $n years"
        }
        return how + if (count == 1) ", once" else if (count > 1) ", $count times" else if (until != null) ", until " + Words.date(until) else ""
    }

    companion object {
        private val UNITS = listOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY")
        val PLACES = listOf("first", "second", "third", "fourth", "last")
        val WORK = (1..5).map { DayOfWeek.of(it) }.toSet()
        const val CUSTOM = 7
        private val DAY = DateTimeFormatter.ofPattern("yyyyMMdd"); private val MOMENT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'")
        private fun code(d: DayOfWeek) = d.name.take(2)
        private fun day(s: String) = DayOfWeek.entries.first { it.name.startsWith(s) }

        /** The Repeats list for an event on [day]. */
        fun names(day: LocalDate): List<String> { val w = day.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()); return listOf("Never", "Every Day", "Every Weekday", "Every $w", "Every 2 Weeks on $w", "Every Month", "Every Year", "Custom") }
        /** The rule for an entry of that list. */
        fun of(n: Int, day: LocalDate): Rule? { val own = setOf(day.dayOfWeek); return when (n) { 1 -> Rule(0); 2 -> Rule(1, days = WORK); 3 -> Rule(1, days = own); 4 -> Rule(1, 2, own); 5 -> Rule(2); 6 -> Rule(3); 7 -> Rule(1, 3, own); else -> null } }
        /** The week of the month [day] is in, 5 when it is the last. */
        fun placeOf(day: LocalDate) = ((day.dayOfMonth - 1) / 7 + 1).let { if (it > 4 || it == 4 && day.plusWeeks(1).month != day.month) 5 else it }

        fun read(text: String?, zone: ZoneId): Rule? {
            if (text.isNullOrBlank()) return null
            val own = Rule(0, raw = text)
            return try {
                val m = text.trim().removePrefix("RRULE:").split(";").filter { '=' in it }.associate { it.substringBefore('=').uppercase() to it.substringAfter('=').uppercase() }
                val unit = UNITS.indexOf(m["FREQ"]); if (unit < 0) return own
                var days = emptySet<DayOfWeek>(); var place = 0; var week: DayOfWeek? = null
                for ((k, v) in m) when (k) {
                    "FREQ", "INTERVAL", "COUNT", "UNTIL", "WKST" -> {}
                    "BYDAY" -> { val l = v.split(","); val at = Regex("([+-]?\\d+)([A-Z]{2})").matchEntire(l[0])
                        if (unit == 1 && l.all { it.length == 2 }) days = l.map(::day).toSet()
                        else if (unit == 2 && l.size == 1 && at != null) { place = at.groupValues[1].toInt().let { if (it == -1) 5 else it }; week = day(at.groupValues[2]); if (place !in 1..5) return own }
                        else return own }
                    "BYMONTHDAY" -> if (unit != 2 || ',' in v || v.startsWith("-")) return own
                    "BYMONTH" -> if (unit != 3 || ',' in v) return own
                    else -> return own
                }
                val until = m["UNTIL"]?.let { if (it.length > 8) LocalDateTime.parse(it.removeSuffix("Z"), DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")).let { t -> if (it.endsWith("Z")) t.atZone(ZoneOffset.UTC).withZoneSameInstant(zone).toLocalDate() else t.toLocalDate() } else LocalDate.parse(it, DAY) }
                Rule(unit, m["INTERVAL"]?.toInt() ?: 1, days, place, week, m["COUNT"]?.toInt() ?: 0, until)
            } catch (e: RuntimeException) { own }
        }
    }
}
