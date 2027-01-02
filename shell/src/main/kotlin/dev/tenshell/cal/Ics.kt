package dev.tenshell.cal

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** What an event is made from, or changed to. */
data class Draft(
    val title: String = "", val place: String = "", val notes: String = "", val from: LocalDateTime, val to: LocalDateTime, val all: Boolean = false,
    val rule: Rule? = null, val cal: Long = 0, val show: Int = 0, val remind: Int? = 15, val zone: String = ZoneId.systemDefault().id, val guests: List<Pair<String, String>> = emptyList(),
)

/** The reminder of a new event, in minutes: 9 in the morning the day before for an all day event. */
fun usual(all: Boolean) = if (all) 900 else 15

/** Reads and writes calendar files. */
object Ics {
    private val DAY = DateTimeFormatter.ofPattern("yyyyMMdd"); private val TIME = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

    fun read(text: String, here: ZoneId = ZoneId.systemDefault()): List<Draft> {
        val lines = text.replace("\r\n", "\n").replace(Regex("\n[ \t]"), "").split("\n")
        val out = ArrayList<Draft>(); var m: HashMap<String, Pair<String, String>>? = null; var inner = 0
        for (l in lines) {
            val head = l.substringBefore(':').uppercase(); val value = l.substringAfter(':', "")
            when {
                head == "BEGIN" && value.trim().uppercase() == "VEVENT" -> { m = HashMap(); inner = 0 }
                head == "BEGIN" && m != null -> inner++
                head == "END" && m != null && inner > 0 -> inner--
                head == "END" && m != null -> { event(m, here)?.let(out::add); m = null }
                // A reminder before the start, from the first alarm that gives one.
                m != null && inner > 0 && head.startsWith("TRIGGER") && "RELATED=END" !in head -> length(value)?.takeIf { it <= 0 }?.let { m.putIfAbsent("ALARM", "" to "${-it / 60}") }
                m != null && inner == 0 -> m.putIfAbsent(head.substringBefore(';'), l.substring(0, head.length).substringAfter(';', "") to value)
            }
        }
        return out
    }
    private fun event(m: Map<String, Pair<String, String>>, here: ZoneId): Draft? {
        val (p, v) = m["DTSTART"] ?: return null; val all = v.trim().length == 8
        fun at(p: String, v: String): LocalDateTime = v.trim().let { s ->
            if (s.length == 8) return LocalDate.parse(s, DAY).atStartOfDay()
            val t = LocalDateTime.parse(s.removeSuffix("Z"), TIME)
            val z = if (s.endsWith("Z")) ZoneOffset.UTC else p.split(';').firstOrNull { it.uppercase().startsWith("TZID=") }?.substringAfter('=')?.trim('"')?.let { try { ZoneId.of(it) } catch (e: Exception) { null } } ?: here
            t.atZone(z).withZoneSameInstant(here).toLocalDateTime()
        }
        return try {
            val a = at(p, v)
            val b = m["DTEND"]?.let { at(it.first, it.second) } ?: m["DURATION"]?.let { length(it.second)?.let(a::plusSeconds) } ?: if (all) a.plusDays(1) else a
            fun words(k: String) = m[k]?.second?.replace(Regex("\\\\(.)")) { if (it.groupValues[1].lowercase() == "n") "\n" else it.groupValues[1] }?.trim().orEmpty()
            Draft(words("SUMMARY"), words("LOCATION"), words("DESCRIPTION"), a, if (b < a) a else b, all, Rule.read(m["RRULE"]?.second?.trim(), here), remind = m["ALARM"]?.second?.toInt() ?: usual(all))
        } catch (e: RuntimeException) { null }
    }
    /** A length such as P1D, PT1H30M or P2W, in seconds. */
    fun length(s: String?): Long? {
        val g = LENGTH.matchEntire(s?.trim().orEmpty())?.groupValues ?: return null
        val n = listOf(604800L, 86400L, 3600L, 60L, 1L).withIndex().sumOf { (i, k) -> (g[i + 2].toLongOrNull() ?: 0L) * k }
        return if (g[1] == "-") -n else n
    }
    private val LENGTH = Regex("([+-]?)P(?:(\\d+)W)?(?:(\\d+)D)?(?:T?(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?")

    fun write(d: Draft, uid: String, here: ZoneId = ZoneId.systemDefault()): String {
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace(",", "\\,").replace(";", "\\;")
        fun at(t: LocalDateTime) = if (d.all) ";VALUE=DATE:" + t.format(DAY) else ":" + t.atZone(here).withZoneSameInstant(ZoneOffset.UTC).format(TIME) + "Z"
        return (listOf("BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//TenShell//Calendar//EN", "BEGIN:VEVENT", "UID:$uid", "DTSTAMP:" + LocalDateTime.now(ZoneOffset.UTC).format(TIME) + "Z", "DTSTART" + at(d.from), "DTEND" + at(d.to), "SUMMARY:" + esc(d.title)) +
            listOfNotNull(d.place.takeIf { it.isNotBlank() }?.let { "LOCATION:" + esc(it) }, d.notes.takeIf { it.isNotBlank() }?.let { "DESCRIPTION:" + esc(it) }, d.rule?.let { "RRULE:" + it.text(if (d.all) null else here) }) +
            d.remind?.let { listOf("BEGIN:VALARM", "ACTION:DISPLAY", "DESCRIPTION:" + esc(d.title), "TRIGGER:-PT${it}M", "END:VALARM") }.orEmpty() +
            listOf("END:VEVENT", "END:VCALENDAR")).joinToString("\r\n", postfix = "\r\n") { it.chunked(70).joinToString("\r\n ") }
    }
}
