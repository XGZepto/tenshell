package dev.tester

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Icon
import android.os.Bundle
import android.util.Log
import android.widget.TextView

class Front : Activity() { override fun onCreate(b: Bundle?) { super.onCreate(b); setContentView(TextView(this).apply { text = "Chatter " + (intent.getStringExtra("who") ?: ""); textSize = 30f; setPadding(20, 80, 20, 20) }) } }

/**
 * A made-up chat app, to try the Hub with:
 *   am broadcast -n dev.tester/.Say --es who Anna --es text "Hello"   [--es group "Climbing"] [--ez mine true]
 *   ... -a mail | note | bar | code | gone --es who Anna
 */
class Say : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("chat", "Chats", NotificationManager.IMPORTANCE_HIGH)); m.createNotificationChannel(NotificationChannel("low", "Other", NotificationManager.IMPORTANCE_LOW))
        val who = i.getStringExtra("who") ?: "Anna"; val text = i.getStringExtra("text") ?: "Hello"; val group = i.getStringExtra("group"); val id = (group ?: who).hashCode()
        fun mine(what: String, f: Int = PendingIntent.FLAG_IMMUTABLE) = PendingIntent.getBroadcast(c, id + what.hashCode(), Intent(c, Say::class.java).setAction(what).putExtra("who", who).putExtra("group", group), f or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(c, id, Intent(c, Front::class.java).putExtra("who", who), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun n(ch: String) = Notification.Builder(c, ch).setSmallIcon(android.R.drawable.sym_action_chat).setContentIntent(open).setAutoCancel(true).setColor(0xFF25A35A.toInt())
        when (i.action) {
            "gone" -> { m.cancel(id); said.remove(id) }
            "read" -> { Log.i("tester", "read $who"); m.cancel(id) }
            "mail" -> m.notify(id, n("chat").setSmallIcon(android.R.drawable.sym_action_email).setCategory(Notification.CATEGORY_EMAIL).setContentTitle(who).setContentText(text).setStyle(Notification.BigTextStyle().bigText("$text\nThe rest of the mail, as far as its notification has it.")).addAction(Notification.Action.Builder(null as Icon?, "Archive", mine("gone")).build()).build())
            "note" -> m.notify(id, n("chat").setContentTitle(who).setContentText(text).addAction(Notification.Action.Builder(null as Icon?, "Snooze", mine("gone")).build()).addAction(Notification.Action.Builder(null as Icon?, "Share", mine("read")).build()).build())
            "bar" -> m.notify(id, n("low").setContentTitle(who).setContentText(text).setOngoing(true).setProgress(100, i.getIntExtra("at", 40), false).addAction(Notification.Action.Builder(null as Icon?, "Cancel", mine("gone")).build()).build())
            else -> {
                val reply = RemoteInput.getResultsFromIntent(i)?.getCharSequence("text")
                if (reply != null) Log.i("tester", "reply to ${group ?: who}: $reply")
                val list = said.getOrPut(id) { ArrayList() }
                val me = Person.Builder().setName("You").build()
                list += if (reply != null) Notification.MessagingStyle.Message(reply, System.currentTimeMillis(), null as Person?) else Notification.MessagingStyle.Message(text, System.currentTimeMillis(), Person.Builder().setName(who).setIcon(face(who)).build())
                val style = Notification.MessagingStyle(me); if (group != null) { style.conversationTitle = group; style.isGroupConversation = true }
                list.takeLast(8).forEach { style.addMessage(it) }
                m.notify(id, n("chat").setCategory(Notification.CATEGORY_MESSAGE).setStyle(style).setOnlyAlertOnce(reply != null).setLargeIcon(face(group ?: who))
                    .addAction(Notification.Action.Builder(null as Icon?, "Reply", mine("say", PendingIntent.FLAG_MUTABLE)).addRemoteInput(RemoteInput.Builder("text").setLabel("Message").setChoices(arrayOf("Yes", "No", "On my way")).build()).setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build())
                    .addAction(Notification.Action.Builder(null as Icon?, "Mark as read", mine("read")).setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build())
                    .addAction(Notification.Action.Builder(null as Icon?, "Mute", mine("mute")).setSemanticAction(Notification.Action.SEMANTIC_ACTION_MUTE).build()).build())
            }
        }
    }
    private fun face(who: String): Icon {
        val b = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888); val k = Canvas(b)
        k.drawColor(Color.HSVToColor(floatArrayOf((who.hashCode() and 0xFFFF) % 360f, .5f, .7f))); k.drawText(who.take(1), 72f, 104f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 90f; color = Color.WHITE; textAlign = Paint.Align.CENTER })
        return Icon.createWithBitmap(b)
    }
    private companion object { val said = HashMap<Int, ArrayList<Notification.MessagingStyle.Message>>() }
}
