package dev.tenshell.cal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

class CalTest {
    private val hk = ZoneId.of("Asia/Hong_Kong"); private val day = LocalDate.of(2026, 12, 15)
    @Before fun words() { Locale.setDefault(Locale.US); Words.day24 = false }
    private fun ev(id: Long, a: String, b: String, all: Boolean = false) = LocalDateTime.parse(a).let { s -> Ev(id, Ev.ms(s, all, hk), Ev.ms(LocalDateTime.parse(b), all, hk), all, "e$id", "", 0, zone = hk) }

    @Test fun rulesKeepTheirMeaning() {
        for (t in listOf("FREQ=DAILY", "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", "FREQ=WEEKLY;INTERVAL=2;BYDAY=TU", "FREQ=MONTHLY;BYDAY=3TU", "FREQ=MONTHLY;BYDAY=-1FR", "FREQ=YEARLY;COUNT=4", "FREQ=MONTHLY;BYDAY=MO,TU;BYSETPOS=1"))
            assertEquals(t, Rule.read(t, hk)!!.text(hk))
        val u = Rule(0, until = day)
        assertEquals("FREQ=DAILY;UNTIL=20261215T155959Z", u.text(hk)); assertEquals("FREQ=DAILY;UNTIL=20261215", u.text(null))
        assertEquals(u, Rule.read(u.text(hk), hk)); assertEquals(u, Rule.read(u.text(null), hk))
        assertNull(Rule.read("", hk))
    }
    @Test fun rulesAreNamed() {
        for (n in 0..7) Rule.of(n, day)?.let { assertEquals(n, it.named(day)) }
        assertEquals(5, Rule.read("FREQ=MONTHLY;BYMONTHDAY=15", hk)!!.named(day))
        assertEquals(6, Rule.read("FREQ=YEARLY;BYMONTH=12", hk)!!.named(day))
        assertEquals(Rule.CUSTOM, Rule.read("FREQ=WEEKLY;BYDAY=MO", hk)!!.named(day))
        assertEquals("Repeats every 2 weeks on Tuesday, 3 times", Rule(1, 2, setOf(DayOfWeek.TUESDAY), count = 3).words(day))
        assertEquals(3, Rule.placeOf(day)); assertEquals(5, Rule.placeOf(LocalDate.of(2026, 12, 29))); assertEquals(5, Rule.placeOf(LocalDate.of(2026, 2, 24)))
    }
    @Test fun eventsFallOnTheirDays() {
        val a = ev(1, "2026-12-15T00:00", "2026-12-16T00:00", true)
        assertEquals(day, a.first); assertEquals(day, a.last)
        val night = ev(2, "2026-12-15T22:00", "2026-12-16T02:00")
        assertEquals(day.plusDays(1), night.last); assertEquals(1320, night.start(day)); assertEquals(1440, night.stop(day)); assertEquals(0, night.start(day.plusDays(1))); assertEquals(120, night.stop(day.plusDays(1)))
        assertEquals(day, ev(3, "2026-12-15T22:00", "2026-12-16T00:00").last); assertEquals(day, ev(4, "2026-12-15T22:00", "2026-12-15T22:00").last)
    }
    @Test fun overlappingEventsStandSideBySide() {
        val l = listOf(ev(1, "2026-12-15T09:00", "2026-12-15T12:00"), ev(2, "2026-12-15T09:30", "2026-12-15T10:00"), ev(3, "2026-12-15T10:00", "2026-12-15T11:00"), ev(4, "2026-12-15T12:00", "2026-12-15T13:00"), ev(5, "2026-12-15T12:00", "2026-12-15T12:00"))
        assertEquals(listOf("1 0/2", "2 1/2", "3 1/2", "4 0/2", "5 1/2"), Ev.lanes(l, day).map { (e, n, of) -> "${e.id} $n/$of" })
        assertEquals(setOf(1L, 2L, 3L), Ev.clashes(l.take(4)).map { it.substringBefore('/').toLong() }.toSet())
    }
    @Test fun timesInWords() {
        val a = LocalDateTime.of(2026, 12, 15, 13, 30)
        assertEquals("1:30 PM - 2:30 PM (1 hr)" to "Tuesday, December 15, 2026", Words.whole(a, a.plusHours(1), false))
        assertEquals("All Day" to "Tuesday, December 15, 2026", Words.whole(day.atStartOfDay(), day.plusDays(1).atStartOfDay(), true))
        assertEquals("All Day (3 days)" to "Dec 15 - Dec 17, 2026", Words.whole(day.atStartOfDay(), day.plusDays(3).atStartOfDay(), true))
        assertEquals("10:00 PM - 12:00 AM (2 hrs)", Words.whole(a.withHour(22).withMinute(0), day.plusDays(1).atStartOfDay(), false).first)
        assertEquals("1 Hour 30 Minutes", Words.span(90)); assertEquals("1 Week", Words.before(10080)); assertEquals("No Reminder", Words.before(null)); assertEquals("12 AM", Words.hour(0)); assertEquals("12 PM", Words.hour(12))
        assertEquals("Dec 13 - Dec 19, 2026", Words.weekOf(Words.first(day))); assertEquals("Week 51", Words.week(day))
    }
    @Test fun calendarFiles() {
        val t = "BEGIN:VCALENDAR\r\nBEGIN:VTIMEZONE\r\nBEGIN:STANDARD\r\nDTSTART:19700101T000000\r\nEND:STANDARD\r\nEND:VTIMEZONE\r\nBEGIN:VEVENT\r\nDTSTART;TZID=\"America/New_York\":20261215T090000\r\nDURATION:PT1H30M\r\nSUMMARY:Lunch\\, the long\r\n  one\r\nDESCRIPTION:a\\nb\r\nBEGIN:VALARM\r\nDESCRIPTION:no\r\nEND:VALARM\r\nRRULE:FREQ=DAILY\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        val d = Ics.read(t, hk).single()
        assertEquals("Lunch, the long one", d.title); assertEquals("a\nb", d.notes); assertEquals(LocalDateTime.of(2026, 12, 15, 22, 0), d.from); assertEquals(d.from.plusMinutes(90), d.to); assertEquals(Rule(0), d.rule)
        val all = Draft("Trip; far", from = day.atStartOfDay(), to = day.plusDays(2).atStartOfDay(), all = true, notes = "x".repeat(200))
        val back = Ics.read(Ics.write(all, "u", hk), hk).single(); assertEquals(all.copy(rule = null), back.copy(zone = all.zone)); assertEquals(d.from, Ics.read(Ics.write(d, "u", hk), hk).single().from)
        assertEquals(604800L + 3600, Ics.length("P1WT1H")); assertNull(Ics.length("x"))
    }

    @Test fun alarms() {
        fun file(more: String, day: String = "20310522T070000Z") = Ics.read("BEGIN:VCALENDAR\nBEGIN:VEVENT\nDTSTART:$day\nSUMMARY:A\n${more}END:VEVENT\nEND:VCALENDAR")[0]
        assertEquals(30, file("BEGIN:VALARM\nTRIGGER:-PT30M\nACTION:DISPLAY\nEND:VALARM\n").remind)
        assertEquals(1440, file("BEGIN:VALARM\nTRIGGER;RELATED=START:-P1D\nEND:VALARM\n").remind)
        assertEquals(15, file("").remind); assertEquals(900, file("", "20310522").remind)
        val d = file("BEGIN:VALARM\nTRIGGER:-PT2H\nEND:VALARM\n"); assertEquals(d, Ics.read(Ics.write(d, "x"))[0])
    }
}
