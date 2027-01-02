package dev.tenshell.cal

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract.CalendarAlerts
import android.util.Log
import dev.tenshell.R
import dev.tenshell.kit.Desk
import java.time.ZoneId

/** Announces events when Android's calendar storage says a reminder is due. */
class Bell : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val wait = goAsync()
        Desk.work.execute { try { if (i.action == GONE) gone(c, i.getLongExtra("alert", 0)) else ring(c) } catch (e: Exception) { Log.w("tenshell", "reminder", e) } finally { wait.finish() } }
    }
    private fun gone(c: Context, id: Long) { c.contentResolver.update(CalendarAlerts.CONTENT_URI, ContentValues().apply { put(CalendarAlerts.STATE, CalendarAlerts.STATE_DISMISSED) }, "_id=$id", null) }

    private fun ring(c: Context) {
        val now = System.currentTimeMillis(); val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(CHANNEL, "Calendar Events", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
        c.contentResolver.query(CalendarAlerts.CONTENT_URI, arrayOf("_id", CalendarAlerts.EVENT_ID, CalendarAlerts.BEGIN, CalendarAlerts.END, CalendarAlerts.TITLE, CalendarAlerts.EVENT_LOCATION, CalendarAlerts.ALL_DAY, CalendarAlerts.CALENDAR_COLOR, CalendarAlerts.SELF_ATTENDEE_STATUS),
            "${CalendarAlerts.STATE}=${CalendarAlerts.STATE_SCHEDULED} AND ${CalendarAlerts.ALARM_TIME}<=$now", null, CalendarAlerts.BEGIN)?.use { q ->
            while (q.moveToNext()) {
                val id = q.getLong(0); val event = q.getLong(1); val begin = q.getLong(2); val end = q.getLong(3); val all = q.getInt(6) == 1
                // An event that is over, or that was declined, is not announced.
                val old = end < now && begin < now - 60_000 || q.getInt(8) == android.provider.CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED
                c.contentResolver.update(CalendarAlerts.CONTENT_URI, ContentValues().apply { put(CalendarAlerts.STATE, if (old) CalendarAlerts.STATE_DISMISSED else CalendarAlerts.STATE_FIRED); put(CalendarAlerts.RECEIVED_TIME, now); put(CalendarAlerts.NOTIFY_TIME, now) }, "_id=$id", null)
                if (old) continue
                Words.day24 = android.text.format.DateFormat.is24HourFormat(c)
                val zone = ZoneId.systemDefault(); val place = q.getString(5).orEmpty()
                val open = PendingIntent.getActivity(c, event.toInt(), Intent(Intent.ACTION_VIEW, Diary.uri(event)).setClass(c, EventActivity::class.java).putExtra("beginTime", begin).putExtra("endTime", end), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                val shut = PendingIntent.getBroadcast(c, id.toInt(), Intent(GONE).setClass(c, Bell::class.java).putExtra("alert", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                m.notify("event", (event * 31 + begin / 60_000).toInt(), Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.calendar).setColor(q.getInt(7) or 0xFF000000.toInt()).setCategory(Notification.CATEGORY_EVENT).setAutoCancel(true).setShowWhen(false)
                    .setContentTitle(q.getString(4).orEmpty().ifBlank { "No Title" }).setContentText(Words.whole(Ev.at(begin, all, zone), Ev.at(end, all, zone), all).first + if (place.isBlank()) "" else ", $place").setContentIntent(open).setDeleteIntent(shut).build())
            }
        }
    }
    companion object { const val CHANNEL = "events"; private const val GONE = "dev.tenshell.cal.GONE" }
}
