package dev.tenshell.texts

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import android.provider.Telephony
import dev.tenshell.R
import dev.tenshell.hub.People
import dev.tenshell.hub.SmsTalk
import dev.tenshell.kit.Desk

/** Says that a text has come, for the sound, the light, the lock screen and the band over the app. */
object Told {
    private const val TEXTS = "texts"; const val REPLY = "reply"
    private fun ready(c: Context) = c.getSystemService(NotificationManager::class.java).also {
        if (it.getNotificationChannel(TEXTS) == null) it.createNotificationChannel(NotificationChannel(TEXTS, "Text Messages", NotificationManager.IMPORTANCE_HIGH).apply { enableLights(true); lightColor = 0xFFFF0000.toInt(); enableVibration(true) })
    }

    fun text(c: Context, thread: Long) {
        val m = ready(c); val t = SmsTalk.of(c, thread)
        val fresh = c.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("_id"), "thread_id=$thread AND read=0 AND type=1", null, null)?.use { it.count } ?: 1
        val lines = t.lines().filter { !it.mine }.takeLast(fresh.coerceIn(1, 8)); if (lines.isEmpty()) return
        val style = Notification.MessagingStyle(Person.Builder().setName("Me").build())
        if (t.group) { style.isGroupConversation = true; style.conversationTitle = t.name }
        for (l in lines) style.addMessage(l.text.ifEmpty { "Picture" }, l.time, Person.Builder().setName(l.who.ifEmpty { t.name }).build())
        val open = PendingIntent.getActivity(c, thread.toInt(), Intent(c, MessagesActivity::class.java).setData(Uri.parse("thread:$thread")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val say = PendingIntent.getBroadcast(c, thread.toInt(), Intent(c, ReplyReceiver::class.java).setData(Uri.parse("thread:$thread")), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        m.notify("text", thread.toInt(), Notification.Builder(c, TEXTS).setSmallIcon(R.drawable.text).setStyle(style).setCategory(Notification.CATEGORY_MESSAGE).setContentIntent(open).setAutoCancel(true)
            .setLargeIcon(t.face).setWhen(lines.last().time).addAction(Notification.Action.Builder(null as Icon?, "Reply", say).addRemoteInput(RemoteInput.Builder(REPLY).setLabel("Reply").build()).setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).setAllowGeneratedReplies(true).build()).build())
    }

    fun failed(c: Context) = ready(c).notify("failed", 0, Notification.Builder(c, TEXTS).setSmallIcon(R.drawable.text).setContentTitle("Message Not Sent").setContentText("Open it to send it again").setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MessagesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)).build())

    fun read(c: Context, thread: Long) = c.getSystemService(NotificationManager::class.java).cancel("text", thread.toInt())
}

class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val text = RemoteInput.getResultsFromIntent(i)?.getCharSequence(Told.REPLY)?.toString() ?: return
        val thread = i.data?.schemeSpecificPart?.toLongOrNull() ?: return
        val done = goAsync()
        Desk.work.execute { try { val t = SmsTalk.of(c, thread); t.send(text); t.read() } finally { done.finish() } }
    }
}
