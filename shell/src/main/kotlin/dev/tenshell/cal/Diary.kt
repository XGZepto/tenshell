package dev.tenshell.cal

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** A calendar of an account on the phone. */
class Cal(val id: Long, val name: String, val account: String, val type: String, val owner: String, val colour: Int, val writes: Boolean, val shown: Boolean, val main: Boolean) {
    val local get() = type == CalendarContract.ACCOUNT_TYPE_LOCAL
}
/** Someone invited to an event. */
class Guest(val name: String, val mail: String, val leads: Boolean, val answer: Int)
/** Everything about one event. */
class Full(val id: Long, val draft: Draft, val cal: Cal?, val colour: Int, val reminders: List<Int>, val guests: List<Guest>, val answer: Int, val writes: Boolean, val series: Boolean)

/** Android's calendar storage, which syncs with the accounts. All calls are for background threads. */
object Diary {
    private val here: ZoneId get() = ZoneId.systemDefault()

    fun cals(c: Context): List<Cal> = c.contentResolver.query(Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE, Calendars.OWNER_ACCOUNT, Calendars.CALENDAR_COLOR, Calendars.CALENDAR_ACCESS_LEVEL, Calendars.VISIBLE, Calendars.IS_PRIMARY), null, null, null)?.use { q ->
        buildList { while (q.moveToNext()) { val own = q.getString(4).orEmpty(); add(Cal(q.getLong(0), q.getString(1).orEmpty(), q.getString(2).orEmpty(), q.getString(3).orEmpty(), own, q.getInt(5) or OPAQUE, q.getInt(6) >= Calendars.CAL_ACCESS_CONTRIBUTOR, q.getInt(7) == 1, q.getInt(8) == 1 || own == q.getString(2))) } }
    }.orEmpty().sortedWith(compareBy({ it.account.lowercase() }, { !it.main }, { it.name.lowercase() }))

    fun show(c: Context, cal: Cal, on: Boolean) { c.contentResolver.update(ContentUris.withAppendedId(Calendars.CONTENT_URI, cal.id), ContentValues().apply { put(Calendars.VISIBLE, if (on) 1 else 0); if (on) put(Calendars.SYNC_EVENTS, 1) }, null, null) }

    private val COLS = arrayOf(Instances.EVENT_ID, Instances.BEGIN, Instances.END, Instances.ALL_DAY, Instances.TITLE, Instances.EVENT_LOCATION, Instances.DISPLAY_COLOR, Instances.RRULE, Instances.HAS_ALARM, Instances.SELF_ATTENDEE_STATUS, Instances.CALENDAR_ACCESS_LEVEL, Instances.STATUS)
    /** The events of the shown calendars from [a] to [b], both included, with [words] in them when given. */
    fun between(c: Context, a: LocalDate, b: LocalDate, words: String = ""): List<Ev> {
        val u = (if (words.isEmpty()) Instances.CONTENT_URI else Instances.CONTENT_SEARCH_URI).buildUpon()
        ContentUris.appendId(u, a.minusDays(1).atStartOfDay(here).toInstant().toEpochMilli()); ContentUris.appendId(u, b.plusDays(2).atStartOfDay(here).toInstant().toEpochMilli())
        if (words.isNotEmpty()) u.appendPath(words)
        return c.contentResolver.query(u.build(), COLS, "${Calendars.VISIBLE}=1", null, null)?.use { q ->
            buildList { while (q.moveToNext()) if (q.getInt(11) != Events.STATUS_CANCELED) add(Ev(q.getLong(0), q.getLong(1), q.getLong(2), q.getInt(3) == 1, q.getString(4).orEmpty(), q.getString(5).orEmpty(), q.getInt(6) or OPAQUE, !q.isNull(7) && q.getString(7).isNotEmpty(), q.getInt(8) == 1, q.getInt(9), q.getInt(10) >= Calendars.CAL_ACCESS_CONTRIBUTOR)) }
        }.orEmpty().filter { it.last >= a && it.first <= b }.sortedWith(ORDER)
    }
    val ORDER = compareBy<Ev>({ it.first }, { !it.whole }, { it.begin }, { it.end }, { it.title })

    /** Reads an event. [begin] and [end] are the time it takes place, or 0 for its own start. */
    fun read(c: Context, id: Long, begin: Long = 0, end: Long = 0): Full? {
        val r = c.contentResolver; val e = ContentUris.withAppendedId(Events.CONTENT_URI, id)
        val who = r.query(Attendees.CONTENT_URI, arrayOf(Attendees.ATTENDEE_NAME, Attendees.ATTENDEE_EMAIL, Attendees.ATTENDEE_RELATIONSHIP, Attendees.ATTENDEE_STATUS), "${Attendees.EVENT_ID}=$id", null, null)?.use { q -> buildList { while (q.moveToNext()) add(Guest(q.getString(0).orEmpty(), q.getString(1).orEmpty(), q.getInt(2) == Attendees.RELATIONSHIP_ORGANIZER, q.getInt(3))) } }.orEmpty()
        val bells = r.query(Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES), "${Reminders.EVENT_ID}=$id", null, Reminders.MINUTES)?.use { q -> buildList { while (q.moveToNext()) add(q.getInt(0).let { if (it < 0) 15 else it }) } }.orEmpty().distinct()
        val cals = cals(c)
        return r.query(e, arrayOf(Events.TITLE, Events.EVENT_LOCATION, Events.DESCRIPTION, Events.DTSTART, Events.DTEND, Events.DURATION, Events.ALL_DAY, Events.EVENT_TIMEZONE, Events.RRULE, Events.CALENDAR_ID, Events.AVAILABILITY, Events.SELF_ATTENDEE_STATUS, Events.DISPLAY_COLOR, Events.ORGANIZER, Events.GUESTS_CAN_MODIFY, Events.DELETED), null, null, null)?.use { q ->
            if (!q.moveToFirst() || q.getInt(15) == 1) return null
            val all = q.getInt(6) == 1; val a = if (begin > 0) begin else q.getLong(3); val zone = q.getString(7)?.takeIf { it.isNotBlank() } ?: here.id
            val b = if (begin > 0 && end >= begin) end else if (!q.isNull(4) && q.getLong(4) > 0) a + q.getLong(4) - q.getLong(3) else a + (Ics.length(q.getString(5)) ?: if (all) 86400L else 3600L) * 1000
            val cal = cals.firstOrNull { it.id == q.getLong(9) }; val rule = q.getString(8)
            val own = cal == null || q.getString(13).isNullOrBlank() || q.getString(13).equals(cal.owner, true) || q.getInt(14) == 1
            Full(id, Draft(q.getString(0).orEmpty(), q.getString(1).orEmpty(), plain(q.getString(2).orEmpty()), Ev.at(a, all, here), Ev.at(b, all, here), all, Rule.read(rule, try { ZoneId.of(zone) } catch (x: Exception) { here }), q.getLong(9), q.getInt(10), bells.firstOrNull(), zone, who.filter { !it.leads && !it.mail.equals(cal?.owner, true) }.map { it.name.ifBlank { it.mail } to it.mail }),
                cal, q.getInt(12) or OPAQUE, bells, who, q.getInt(11), cal?.writes == true && own, !rule.isNullOrBlank())
        }
    }
    /** Notes from a web calendar can be HTML. */
    private fun plain(s: String) = if (Regex("<(br|p|a|b|i|u|ul|li|span|html)\\b", RegexOption.IGNORE_CASE).containsMatchIn(s)) android.text.Html.fromHtml(s.replace("\n", "<br>"), 0).toString().trim() else s.trim()

    private fun values(d: Draft, whole: Boolean) = ContentValues().apply {
        val zone = if (d.all) ZoneId.of("UTC") else try { ZoneId.of(d.zone).takeIf { d.zone != "UTC" } ?: here } catch (e: Exception) { here }
        val a = Ev.ms(d.from, d.all, here); val b = Ev.ms(d.to, d.all, here)
        put(Events.TITLE, d.title.trim()); put(Events.EVENT_LOCATION, d.place.trim()); put(Events.DESCRIPTION, d.notes.trim())
        put(Events.DTSTART, a); put(Events.ALL_DAY, if (d.all) 1 else 0); put(Events.EVENT_TIMEZONE, zone.id); put(Events.AVAILABILITY, d.show); put(Events.HAS_ALARM, if (d.remind == null) 0 else 1)
        val long = if (d.all) "P${maxOf(1, (b - a) / Ev.DAY)}D" else "P${(b - a) / 1000}S"
        if (!whole) put(Events.DURATION, long)
        else if (d.rule != null) { put(Events.RRULE, d.rule.text(if (d.all) null else here)); put(Events.DURATION, long); putNull(Events.DTEND) } else { putNull(Events.RRULE); putNull(Events.DURATION); put(Events.DTEND, maxOf(b, if (d.all) a + Ev.DAY else a)) }
    }

    /** Saves a new event, or a changed one when [id] is given. With [only], just the time that began then. Returns its id. */
    fun save(c: Context, d: Draft, id: Long? = null, only: Long? = null): Long {
        val r = c.contentResolver; val cal = cals(c).firstOrNull { it.id == d.cal }; val before = id?.let { read(c, it) }
        val at = when {
            id == null -> ContentUris.parseId(r.insert(Events.CONTENT_URI, values(d, true).apply { put(Events.CALENDAR_ID, d.cal) })!!)
            only != null -> ContentUris.parseId(r.insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, id), values(d, false).apply { put(Events.ORIGINAL_INSTANCE_TIME, only) })!!)
            else -> { r.update(ContentUris.withAppendedId(Events.CONTENT_URI, id), values(d, true), null, null); id }
        }
        if (id == null || d.remind != before?.reminders?.firstOrNull()) remind(c, at, d.remind)
        if (only == null && cal?.local != true) guests(c, at, before?.guests.orEmpty(), before?.draft?.guests.orEmpty(), d.guests, cal)
        return at
    }
    fun remind(c: Context, id: Long, minutes: Int?) {
        val r = c.contentResolver; r.delete(Reminders.CONTENT_URI, "${Reminders.EVENT_ID}=$id", null)
        if (minutes != null) r.insert(Reminders.CONTENT_URI, ContentValues().apply { put(Reminders.EVENT_ID, id); put(Reminders.MINUTES, minutes); put(Reminders.METHOD, Reminders.METHOD_ALERT) })
    }
    private fun guests(c: Context, id: Long, all: List<Guest>, was: List<Pair<String, String>>, now: List<Pair<String, String>>, cal: Cal?) {
        if (was.map { it.second } == now.map { it.second }) return
        fun row(name: String, mail: String, leads: Boolean) = ContentProviderOperation.newInsert(Attendees.CONTENT_URI).withValue(Attendees.EVENT_ID, id).withValue(Attendees.ATTENDEE_NAME, name).withValue(Attendees.ATTENDEE_EMAIL, mail)
            .withValue(Attendees.ATTENDEE_RELATIONSHIP, if (leads) Attendees.RELATIONSHIP_ORGANIZER else Attendees.RELATIONSHIP_ATTENDEE).withValue(Attendees.ATTENDEE_TYPE, Attendees.TYPE_REQUIRED).withValue(Attendees.ATTENDEE_STATUS, if (leads) Attendees.ATTENDEE_STATUS_ACCEPTED else Attendees.ATTENDEE_STATUS_INVITED).build()
        val out = ArrayList<ContentProviderOperation>()
        for ((_, m) in was) if (now.none { it.second == m }) out += ContentProviderOperation.newDelete(Attendees.CONTENT_URI).withSelection("${Attendees.EVENT_ID}=? AND ${Attendees.ATTENDEE_EMAIL}=?", arrayOf("$id", m)).build()
        if (all.isEmpty() && cal != null && cal.owner.isNotBlank()) out += row("", cal.owner, true)
        for ((n, m) in now) if (was.none { it.second == m }) out += row(n.takeIf { it != m }.orEmpty(), m, false)
        c.contentResolver.applyBatch(CalendarContract.AUTHORITY, out)
    }
    /** Deletes an event, or with [only] just the time that began then. */
    fun delete(c: Context, id: Long, only: Long? = null) {
        if (only == null) c.contentResolver.delete(ContentUris.withAppendedId(Events.CONTENT_URI, id), null, null)
        else c.contentResolver.insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, id), ContentValues().apply { put(Events.ORIGINAL_INSTANCE_TIME, only); put(Events.STATUS, Events.STATUS_CANCELED) })
    }
    fun show(c: Context, id: Long, as_: Int) { c.contentResolver.update(ContentUris.withAppendedId(Events.CONTENT_URI, id), ContentValues().apply { put(Events.AVAILABILITY, as_) }, null, null) }
    /** Answers an invitation for the owner of the calendar. */
    fun answer(c: Context, f: Full, with: Int) { c.contentResolver.update(Attendees.CONTENT_URI, ContentValues().apply { put(Attendees.ATTENDEE_STATUS, with) }, "${Attendees.EVENT_ID}=? AND ${Attendees.ATTENDEE_EMAIL}=?", arrayOf("${f.id}", f.cal?.owner.orEmpty())) }
    fun uri(id: Long): Uri = ContentUris.withAppendedId(Events.CONTENT_URI, id)
    fun start(c: Context, id: Long): LocalDateTime? = read(c, id)?.draft?.from
    private const val OPAQUE = 0xFF000000.toInt()
}
