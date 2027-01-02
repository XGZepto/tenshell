package dev.tenshell.clock

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import org.json.JSONArray
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/**
 * An alarm at [at] minutes after midnight. It rings once, or on [days]. [snooze] is in minutes, 0 for none.
 * [tone] is null for the phone's alarm tone and "" for none. [due] is when it rings next and [later] when
 * it rings again after a snooze, both 0 for never.
 */
data class Alarm(val id: Long, val at: Int, val on: Boolean = true, val name: String = "", val days: Set<DayOfWeek> = emptySet(), val snooze: Int = 10, val vibrate: Boolean = true, val tone: String? = null, val due: Long = 0, val later: Long = 0) {
    val lit get() = on || later > 0
    /** The next time it rings by itself. */
    val next: Long get() = listOf(later, if (on) due else 0L).filter { it > 0 }.minOrNull() ?: 0L
    fun following(now: ZonedDateTime): ZonedDateTime = (0..8L).map { ZonedDateTime.of(now.toLocalDate().plusDays(it), java.time.LocalTime.of(at / 60, at % 60), now.zone) }.first { it > now && (days.isEmpty() || it.dayOfWeek in days) }
}

/** What the clock keeps. It can be read before the first unlock after a restart. */
object Clock {
    const val FIRE = "dev.tenshell.clock.FIRE"; const val TIMER = "dev.tenshell.clock.TIMER"
    /** An alarm that should have rung longer ago than this is missed. */
    const val LATE = 10 * 60_000L
    private val main = Handler(Looper.getMainLooper())
    private val heard = LinkedHashSet<() -> Unit>()
    fun hear(f: () -> Unit) { heard += f }
    fun unhear(f: () -> Unit) { heard -= f }
    fun told() { main.post { heard.toList().forEach { it() } } }
    fun kept(c: Context) = c.applicationContext.createDeviceProtectedStorageContext().getSharedPreferences("clock", 0)!!
    fun intent(c: Context, what: String, code: Int) = PendingIntent.getBroadcast(c, code, Intent(what).setClass(c, ClockReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)!!
    fun boots(c: Context) = Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT, 0)
}

object Alarms {
    @Synchronized fun all(c: Context): List<Alarm> = try {
        val a = JSONArray(Clock.kept(c).getString("alarms", "[]")); (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Alarm(o.getLong("id"), o.getInt("at"), o.getBoolean("on"), o.optString("name"), o.getJSONArray("days").let { d -> (0 until d.length()).map { DayOfWeek.of(d.getInt(it)) }.toSet() }, o.optInt("snooze", 10), o.optBoolean("vibrate", true), if (o.has("tone")) o.getString("tone") else null, o.optLong("due"), o.optLong("later"))
        }.sortedWith(compareBy({ it.at }, { it.id }))
    } catch (e: org.json.JSONException) { emptyList() }
    private fun keep(c: Context, l: List<Alarm>) {
        val a = JSONArray(); for (x in l) a.put(JSONObject().put("id", x.id).put("at", x.at).put("on", x.on).put("name", x.name).put("days", JSONArray(x.days.map { it.value })).put("snooze", x.snooze).put("vibrate", x.vibrate).also { if (x.tone != null) it.put("tone", x.tone) }.put("due", x.due).put("later", x.later))
        Clock.kept(c).edit().putString("alarms", a.toString()).commit(); set(c); Clock.told()
    }
    private fun fresh(a: Alarm) = if (a.on) a.copy(due = a.following(ZonedDateTime.now()).toInstant().toEpochMilli()) else a.copy(due = 0)

    /** Adds the alarm, or replaces the one with its id. Returns it with its next time. */
    @Synchronized fun save(c: Context, a: Alarm): Alarm { val x = fresh(a).let { if (it.id == 0L) it.copy(id = (all(c).maxOfOrNull { y -> y.id } ?: 0) + 1) else it }; keep(c, all(c).filter { it.id != x.id } + x); return x }
    /** Keeps the details of an alarm without changing when it rings. */
    @Synchronized fun detail(c: Context, a: Alarm) = keep(c, all(c).map { if (it.id == a.id) a.copy(on = it.on, due = it.due, later = it.later) else it })
    @Synchronized fun turn(c: Context, ids: Collection<Long>, on: Boolean) { keep(c, all(c).map { if (it.id in ids) fresh(it.copy(on = on, later = 0)) else it }); if (!on) unring(c, ids) }
    @Synchronized fun delete(c: Context, ids: Collection<Long>) { keep(c, all(c).filter { it.id !in ids }); unring(c, ids) }
    @Synchronized fun unsnooze(c: Context, ids: Collection<Long>) = keep(c, all(c).map { if (it.id in ids) it.copy(later = 0) else it })

    /** Gives Android the next time to ring. */
    private fun set(c: Context) {
        val m = c.getSystemService(AlarmManager::class.java); val next = all(c).map { it.next }.filter { it > 0 }.minOrNull(); val run = Clock.intent(c, Clock.FIRE, 1)
        if (next == null) m.cancel(run) else m.setAlarmClock(AlarmManager.AlarmClockInfo(next, PendingIntent.getActivity(c, 3, Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).setClass(c, ClockActivity::class.java), PendingIntent.FLAG_IMMUTABLE)), run)
    }

    /** The ringing alarms, and since when. */
    fun ringing(c: Context): List<Alarm> { val ids = Clock.kept(c).getString("ringing", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }; return if (ids.isEmpty()) emptyList() else all(c).filter { it.id in ids } }
    fun since(c: Context) = Clock.kept(c).getLong("since", 0)
    private fun ring(c: Context, l: Collection<Long>) { Clock.kept(c).edit().putString("ringing", l.joinToString(",")).also { if (l.isNotEmpty()) it.putLong("since", System.currentTimeMillis()) }.commit(); Clock.told() }
    private fun unring(c: Context, ids: Collection<Long>) { val l = ringing(c).map { it.id }; if (l.any { it in ids }) { ring(c, l - ids.toSet()); Ringer.look(c) } }

    /** Starts the alarms that are due. Returns the missed ones. */
    @Synchronized fun fire(c: Context): List<Alarm> {
        val now = System.currentTimeMillis(); val l = all(c).filter { it.next in 1..now + 1500 }; if (l.isEmpty()) { set(c); return emptyList() }
        val (late, due) = l.partition { now - it.next > Clock.LATE }
        // An alarm that rings once is off from now on.
        keep(c, all(c).map { a -> if (a !in l) a else if (a.days.isEmpty() && a.later == 0L) a.copy(on = false, due = 0) else if (a.later > 0 && a.due !in 1..now + 1500) a.copy(later = 0) else fresh(a.copy(later = 0)) })
        if (due.isNotEmpty()) ring(c, (ringing(c).map { it.id } + due.map { it.id }).distinct())
        return late
    }
    /** Works out the next times again after a change of the clock or the time zone. */
    @Synchronized fun again(c: Context) = keep(c, all(c).map(::fresh))

    @Synchronized fun dismiss(c: Context) = ring(c, emptyList())
    /** Silences the ringing alarms. Those with a snooze ring again after [minutes], or after their own time. */
    @Synchronized fun snooze(c: Context, minutes: Int = 0) { val ids = ringing(c).map { it.id }; keep(c, all(c).map { a -> if (a.id in ids && (a.snooze > 0 || minutes > 0)) a.copy(later = System.currentTimeMillis() / 1000 * 1000 + 60_000L * if (minutes > 0) minutes else a.snooze) else a }); ring(c, emptyList()) }

    /** How long until an alarm rings. */
    fun until(at: Long, now: Long = System.currentTimeMillis()): String {
        val m = (at - now + 59_999) / 60_000; val d = m / 1440; val h = m % 1440 / 60; val r = m % 60
        fun n(x: Long, s: String) = "$x $s${if (x == 1L) "" else "s"}"
        return if (m <= 1) "Alarm in less than a minute" else "Alarm in " + listOfNotNull(if (d > 0) n(d, "day") else null, if (h > 0) n(h, "hour") else null, if (r > 0 && d == 0L) n(r, "minute") else null).joinToString(" and ")
    }
    fun words(days: Set<DayOfWeek>): String = when {
        days.isEmpty() -> "No Recurrence"; days.size == 7 -> "Daily"
        days == WEEK -> "Weekdays"; days == END -> "Weekends"; else -> ""
    }
    private val END = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY); private val WEEK = DayOfWeek.entries.toSet() - END
}

/** The timer. While it runs, [left] counts down in ms. */
object Timer {
    /** The time it was set to, in ms. */
    fun set(c: Context) = Clock.kept(c).getLong("timer", 0)
    fun runs(c: Context) = Clock.kept(c).getLong("timerEnd", 0) > 0
    fun rings(c: Context) = Clock.kept(c).getBoolean("timerRings", false)
    fun left(c: Context): Long { val k = Clock.kept(c); val end = k.getLong("timerEnd", 0); return if (end == 0L) k.getLong("timerLeft", 0) else maxOf(0, end - now(c, k.getInt("timerBoot", 0), k.getLong("timerWall", 0))) }
    /** The running time of the phone, carried over a restart by its clock. */
    private fun now(c: Context, boot: Int, wall: Long) = if (boot == Clock.boots(c)) SystemClock.elapsedRealtime() else System.currentTimeMillis() - wall

    fun put(c: Context, ms: Long) { val loud = rings(c); Clock.kept(c).edit().putLong("timer", ms).putLong("timerLeft", ms).putLong("timerEnd", 0).putBoolean("timerRings", false).commit(); plan(c); if (loud) Ringer.look(c) }
    fun start(c: Context) { val l = left(c); if (l > 0) { val up = SystemClock.elapsedRealtime(); Clock.kept(c).edit().putLong("timerEnd", up + l).putInt("timerBoot", Clock.boots(c)).putLong("timerWall", System.currentTimeMillis() - up).commit(); plan(c) } }
    fun pause(c: Context) { Clock.kept(c).edit().putLong("timerLeft", left(c)).putLong("timerEnd", 0).commit(); plan(c) }
    fun reset(c: Context) = put(c, set(c))
    /** Stops the ringing, and with [more] runs again for that long. */
    fun quiet(c: Context, more: Long = 0) { Clock.kept(c).edit().putBoolean("timerRings", false).putLong("timerEnd", 0).putLong("timerLeft", if (more > 0) more else set(c)).commit(); if (more > 0) start(c) else plan(c) }
    fun fire(c: Context) { if (runs(c) && left(c) <= 500) Clock.kept(c).edit().putLong("timerEnd", 0).putLong("timerLeft", 0).putBoolean("timerRings", true).putLong("timerSince", System.currentTimeMillis()).commit(); plan(c) }
    fun since(c: Context) = Clock.kept(c).getLong("timerSince", 0)
    /** Sets the time to ring and the notification that counts down. */
    fun plan(c: Context) {
        val m = c.getSystemService(AlarmManager::class.java); val run = Clock.intent(c, Clock.TIMER, 2)
        if (runs(c)) m.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + left(c), run) else m.cancel(run)
        Ringer.count(c); Clock.told()
    }
}

/** The stopwatch. [laps] are the times at which Lap was pressed. */
object Stopwatch {
    fun runs(c: Context) = Clock.kept(c).getLong("watchFrom", 0) != 0L
    fun at(c: Context): Long { val k = Clock.kept(c); val from = k.getLong("watchFrom", 0); return k.getLong("watchHad", 0) + if (from == 0L) 0 else maxOf(0, System.currentTimeMillis() - from) }
    fun laps(c: Context) = Clock.kept(c).getString("laps", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
    fun turn(c: Context) { val k = Clock.kept(c); if (runs(c)) k.edit().putLong("watchHad", at(c)).putLong("watchFrom", 0).apply() else k.edit().putLong("watchFrom", System.currentTimeMillis()).apply(); Clock.told() }
    fun lap(c: Context) { Clock.kept(c).edit().putString("laps", (laps(c) + at(c)).joinToString(",")).apply(); Clock.told() }
    fun reset(c: Context) { Clock.kept(c).edit().putLong("watchHad", 0).putLong("watchFrom", 0).putString("laps", "").apply(); Clock.told() }
}

/** A city of the world clock. */
data class City(val name: String, val country: String, val zone: String) {
    fun time(now: Instant = Instant.now()): ZonedDateTime = now.atZone(ZoneId.of(zone))
    companion object {
        private var known: List<City>? = null
        fun all(c: Context) = known ?: c.assets.open("cities.txt").bufferedReader().readLines().mapNotNull { l -> l.split('|').takeIf { it.size == 3 && it[2] in ZONES }?.let { City(it[0], it[1], it[2]) } }.also { known = it }
        private val ZONES = ZoneId.getAvailableZoneIds()
        fun kept(c: Context): List<City> = Clock.kept(c).getString("cities", "").orEmpty().lines().mapNotNull { l -> l.split('|').takeIf { it.size == 3 && it[2] in ZONES }?.let { City(it[0], it[1], it[2]) } }
        fun keep(c: Context, l: List<City>) { Clock.kept(c).edit().putString("cities", l.joinToString("\n") { "${it.name}|${it.country}|${it.zone}" }).apply(); Clock.told() }
    }
}

/** Times in words. */
object Say {
    /** The day and the difference in time, for example "Tomorrow, 2 hours ahead". */
    fun apart(days: Long, seconds: Int): String {
        val day = if (days < 0) "Yesterday" else if (days > 0) "Tomorrow" else "Today"; val m = abs(seconds) / 60; if (m == 0) return "$day, same time"
        val h = if (m % 60 == 0) "${m / 60}" else if (m % 60 == 30) "${m / 60}.5" else "${m / 60}:${m % 60}"
        return "$day, $h hour${if (m == 60) "" else "s"} ${if (seconds > 0) "ahead" else "behind"}"
    }
    fun lap(ms: Long): String { val s = ms / 1000; val t = "%02d:%02d.%02d".format(s / 60 % 60, s % 60, ms % 1000 / 10); return if (s >= 3600) "${s / 3600}:$t" else t }
    fun left(s: Int) = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
