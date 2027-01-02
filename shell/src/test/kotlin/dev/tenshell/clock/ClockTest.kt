package dev.tenshell.clock

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.DayOfWeek.*
import java.time.ZonedDateTime

class ClockTest {
    private fun next(at: Int, now: String, vararg days: DayOfWeek) = Alarm(1, at, days = days.toSet()).following(ZonedDateTime.parse(now)).toString()

    @Test fun ringsTodayOrTomorrow() {
        assertEquals("2027-01-03T07:30+08:00[Asia/Hong_Kong]", next(450, "2027-01-03T07:29:59+08:00[Asia/Hong_Kong]"))
        assertEquals("2027-01-04T07:30+08:00[Asia/Hong_Kong]", next(450, "2027-01-03T07:30:00+08:00[Asia/Hong_Kong]"))
    }
    @Test fun ringsOnItsDays() {
        assertEquals("2027-01-04T07:30+08:00[Asia/Hong_Kong]", next(450, "2027-01-01T08:00+08:00[Asia/Hong_Kong]", MONDAY, FRIDAY))
        assertEquals("2027-01-10T07:30+08:00[Asia/Hong_Kong]", next(450, "2027-01-03T08:00+08:00[Asia/Hong_Kong]", SUNDAY))
    }
    @Test fun keepsItsTimeWhenTheClocksChange() {
        assertEquals("2027-03-28T07:00+02:00[Europe/Paris]", next(420, "2027-03-27T12:00+01:00[Europe/Paris]"))
        // 2:30 doesn't exist that night, so it rings an hour later.
        assertEquals("2027-03-28T03:30+02:00[Europe/Paris]", next(150, "2027-03-27T12:00+01:00[Europe/Paris]"))
    }
    @Test fun theEarlierOfSnoozeAndNextTimeCounts() {
        assertEquals(50L, Alarm(1, 0, due = 100, later = 50).next); assertEquals(40L, Alarm(1, 0, due = 40, later = 50).next)
        assertEquals(50L, Alarm(1, 0, on = false, due = 40, later = 50).next); assertEquals(0L, Alarm(1, 0, on = false).next)
    }
    @Test fun saysHowLong() {
        assertEquals("Alarm in less than a minute", Alarms.until(50_000, 0)); assertEquals("Alarm in 5 minutes", Alarms.until(299_000, 0))
        assertEquals("Alarm in 1 hour and 1 minute", Alarms.until(3_660_000, 0)); assertEquals("Alarm in 2 days and 3 hours", Alarms.until(51 * 3_600_000L + 60_000, 0))
    }
    @Test fun words() {
        assertEquals("Weekdays", Alarms.words(setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY))); assertEquals("", Alarms.words(setOf(MONDAY)))
        assertEquals("Yesterday, 13 hours behind", Say.apart(-1, -13 * 3600)); assertEquals("Today, 1 hour ahead", Say.apart(0, 3600)); assertEquals("Today, 2.5 hours behind", Say.apart(0, -9000))
        assertEquals("01:02.34", Say.lap(62_340)); assertEquals("1:00:00.00", Say.lap(3_600_000)); assertEquals("1:00:05", Say.left(3605))
    }
}
