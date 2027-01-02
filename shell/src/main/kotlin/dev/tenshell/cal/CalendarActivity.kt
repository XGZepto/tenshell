package dev.tenshell.cal

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import dev.tenshell.kit.AppActivity
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Page
import java.time.ZoneId

/** Calendar. */
class CalendarActivity : AppActivity() {
    override fun first() = CalendarPage(this)
    /** Opens on the day another app asks for. */
    override fun asked(i: Intent) {
        val p = i.data?.pathSegments.orEmpty(); val at = if (p.firstOrNull() == "time") p.getOrNull(1)?.toLongOrNull() ?: System.currentTimeMillis() else i.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0)
        if (at > 0) { pages.popTo(pages.first); (pages.first as CalendarPage).go(Ev.at(at, false, ZoneId.systemDefault()).toLocalDate()) }
    }
}

/** An event opened by another app to view, edit or add. It closes when done. */
class EventActivity : AppActivity() {
    override fun first(): Page {
        val i = intent; val id = i.data?.takeIf { it.authority == CalendarContract.AUTHORITY }?.lastPathSegment?.toLongOrNull()
        val a = i.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0); val b = i.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0)
        return when {
            id != null && i.action == Intent.ACTION_EDIT -> EditPage(this, id, EditPage.fresh(null))
            id != null -> EventPage(this, id, a, b)
            i.data != null && i.action == Intent.ACTION_VIEW -> EditPage(this, null, EditPage.fresh(null)).also { file(i.data!!) }
            else -> EditPage(this, null, given(i, a, b))
        }
    }
    override fun onCreate(saved: Bundle?) { super.onCreate(saved); pages.out = { finish() } }

    private fun given(i: Intent, a: Long, b: Long): Draft {
        val all = i.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false) || i.getBooleanExtra(Events.ALL_DAY, false); val here = ZoneId.systemDefault()
        val new = EditPage.fresh(if (a > 0) Ev.at(a, false, here) else null); val to = if (b > a && a > 0) Ev.at(b, false, here) else new.to
        val d = new.copy(title = i.getStringExtra(Events.TITLE).orEmpty(), place = i.getStringExtra(Events.EVENT_LOCATION).orEmpty(), notes = i.getStringExtra(Events.DESCRIPTION).orEmpty(), to = to, show = i.getIntExtra(Events.AVAILABILITY, 0), rule = i.getStringExtra(Events.RRULE)?.takeIf { RULE.matches(it) }?.let { Rule.read(it, here) },
            guests = i.getStringExtra(Intent.EXTRA_EMAIL)?.split(',', ';')?.map { it.trim() }?.filter { it.isNotEmpty() }?.map { it to it }.orEmpty())
        // All day times from another app can be in UTC or in local time.
        return if (!all) d else { val x = if (a > 0 && a % Ev.DAY == 0L) Ev.at(a, true, here) else d.from; val y = if (b > 0 && b % Ev.DAY == 0L) Ev.at(b, true, here) else d.to; d.copy(all = true, remind = usual(true), from = x.toLocalDate().atStartOfDay(), to = maxOf(x.toLocalDate().plusDays(1), y.toLocalDate().let { if (y.toLocalTime() > java.time.LocalTime.MIDNIGHT) it.plusDays(1) else it }).atStartOfDay()) }
    }
    private companion object { val RULE = Regex("FREQ=[A-Z]+(;[A-Z]+=[A-Z0-9,+-]+)*;?") }
    /** A calendar file shows as an event that can be saved. */
    private fun file(u: Uri) = Desk.work.execute {
        val l = try { contentResolver.openInputStream(u)?.use { Ics.read(it.readBytes().decodeToString()) } } catch (e: Exception) { null }.orEmpty()
        runOnUiThread { if (l.isEmpty()) { pages.toast.say("No event in this file"); window.decorView.postDelayed({ finish() }, 1500) } else { val p = EditPage(this, null, l[0]); pages.swap(p) } }
    }
}
