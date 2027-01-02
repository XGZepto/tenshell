package dev.tenshell.cal

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** One event on the calendar. A repeating event gives one of these for each time it takes place. */
class Ev(
    val id: Long, val begin: Long, val end: Long, val all: Boolean, val title: String, val place: String, val colour: Int,
    val repeats: Boolean = false, val reminds: Boolean = false, val answer: Int = 0, val writes: Boolean = true, zone: ZoneId = ZoneId.systemDefault(),
) {
    val key = "$id/$begin"
    val from: LocalDateTime = at(begin, all, zone)
    val to: LocalDateTime = at(maxOf(end, begin), all, zone)
    val first: LocalDate = from.toLocalDate()
    val last: LocalDate = if (to > from) to.minusNanos(1).toLocalDate() else first
    /** Shown in the all day row: all day, or a day or longer. */
    val whole = all || end - begin >= DAY
    val name get() = title.ifBlank { "No Title" }
    fun on(d: LocalDate) = d in first..last
    /** Minutes from midnight on day [d], within that day. */
    fun start(d: LocalDate) = if (first < d) 0 else from.hour * 60 + from.minute
    fun stop(d: LocalDate) = if (to.toLocalDate() > d) 1440 else to.hour * 60 + to.minute
    val times: String get() = Words.whole(from, to, all).first

    companion object {
        const val DAY = 86_400_000L
        /** All day events are kept in UTC. */
        fun at(ms: Long, all: Boolean, zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), if (all) ZoneOffset.UTC else zone)
        fun ms(t: LocalDateTime, all: Boolean, zone: ZoneId) = t.atZone(if (all) ZoneOffset.UTC else zone).toInstant().toEpochMilli()

        /** Places the events of day [d] side by side where they overlap. Gives the lane and the number of lanes of each. */
        fun lanes(l: List<Ev>, d: LocalDate): List<Triple<Ev, Int, Int>> {
            val out = ArrayList<Triple<Ev, Int, Int>>(); val group = ArrayList<Pair<Ev, Int>>(); val ends = ArrayList<Int>(); var low = 0
            fun close() { group.mapTo(out) { (e, n) -> Triple(e, n, ends.size) }; group.clear(); ends.clear() }
            for (e in l.filter { !it.whole && it.on(d) }.sortedWith(compareBy({ it.start(d) }, { -it.stop(d) }, { it.id }))) {
                val a = e.start(d); val b = maxOf(e.stop(d), a + LEAST)
                if (a >= low) close()
                val n = ends.indexOfFirst { it <= a }.let { if (it < 0) { ends += b; ends.size - 1 } else { ends[it] = b; it } }
                group += e to n; low = maxOf(if (group.size == 1) 0 else low, b)
            }
            close(); return out
        }
        /** Events that share time with another one. */
        fun clashes(l: List<Ev>): Set<String> { val t = l.filter { !it.whole }.sortedBy { it.begin }; val out = HashSet<String>(); for ((n, a) in t.withIndex()) for (b in t.drop(n + 1)) { if (b.begin >= a.end) break; out += a.key; out += b.key }; return out }
        /** The fewest minutes an event is drawn as. */
        const val LEAST = 25
    }
}
