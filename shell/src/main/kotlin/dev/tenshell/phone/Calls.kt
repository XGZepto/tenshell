package dev.tenshell.phone

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import dev.tenshell.kit.Desk
import dev.tenshell.people.Match
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class Call(val id: Long, val number: String, val type: Int, val at: Long, val long: Long, val name: String, val fresh: Boolean) {
    val day: LocalDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()
    val missed get() = type == CallLog.Calls.MISSED_TYPE
}
/** Calls in a row with one number, of one kind, on one day. */
class Run(val calls: List<Call>) { val last get() = calls[0]; val key get() = "call${calls.last().id}" }

/** The phone's own list of calls. */
class Calls(private val c: Context, private val changed: (List<Call>) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val load = Runnable { Desk.work.execute { val l = try { read(c) } catch (e: Exception) { emptyList() }; main.post { changed(l) } } }
    private val watch = object : ContentObserver(main) { override fun onChange(self: Boolean) = soon() }
    fun open() { c.contentResolver.registerContentObserver(CallLog.Calls.CONTENT_URI, true, watch); soon(0) }
    fun close() = c.contentResolver.unregisterContentObserver(watch)
    fun soon(wait: Long = 120) { main.removeCallbacks(load); main.postDelayed(load, wait) }

    companion object {
        fun read(c: Context, most: Int = 1000): List<Call> {
            val out = ArrayList<Call>()
            c.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf("_id", "number", "type", "date", "duration", "name", "new", "presentation"), null, null, "date DESC")?.use {
                while (it.moveToNext() && out.size < most) out += Call(it.getLong(0), if (it.getInt(7) == CallLog.Calls.PRESENTATION_ALLOWED) it.getString(1).orEmpty() else "", it.getInt(2), it.getLong(3), it.getLong(4), it.getString(5).orEmpty(), it.getInt(6) == 1)
            }
            return out
        }
        fun runs(all: List<Call>): List<Run> {
            val out = ArrayList<ArrayList<Call>>()
            for (x in all) { val o = out.lastOrNull()?.last(); if (o != null && o.type == x.type && o.day == x.day && (o.number == x.number || Match.same(o.number, x.number))) out.last() += x else out += arrayListOf(x) }
            return out.map(::Run)
        }
        fun drop(c: Context, l: List<Call>, then: () -> Unit = {}) = Desk.work.execute { for (x in l) c.contentResolver.delete(ContentUris.withAppendedId(CallLog.Calls.CONTENT_URI, x.id), null, null); Handler(Looper.getMainLooper()).post(then) }
        /** All of them, or the missed ones. */
        fun clear(c: Context, missed: Boolean) = Desk.work.execute { c.contentResolver.delete(CallLog.Calls.CONTENT_URI, if (missed) "type=${CallLog.Calls.MISSED_TYPE}" else null, null) }
        /** The missed ones were looked at. */
        fun seen(c: Context) = Desk.work.execute { try { c.contentResolver.update(CallLog.Calls.CONTENT_URI, ContentValues().apply { put("new", 0); put("is_read", 1) }, "new=1 AND type=${CallLog.Calls.MISSED_TYPE}", null); c.getSystemService(android.telecom.TelecomManager::class.java).cancelMissedCallsNotification() } catch (e: Exception) {} }
    }
}
