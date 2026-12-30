package dev.tenshell.mail

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.Uri
import dev.tenshell.R
import dev.tenshell.hub.People
import dev.tenshell.kit.Desk
import dev.tenshell.system.homeIntent

/** Says that a letter has come: for the sound, the light, the lock screen and the band over the app. */
object Told {
    private const val MAIL = "mail"; private const val SAY = "say"
    private fun ready(c: Context) = c.getSystemService(NotificationManager::class.java).also {
        if (it.getNotificationChannel(MAIL) == null) it.createNotificationChannel(NotificationChannel(MAIL, "Email", NotificationManager.IMPORTANCE_HIGH).apply { enableLights(true); lightColor = 0xFFFF0000.toInt(); enableVibration(true) })
    }
    private fun open(c: Context, id: Long) = PendingIntent.getActivity(c, id.toInt(), homeIntent(c).setData(Uri.parse("letter:$id")).putExtra("talk", "letter$id"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun back(c: Context, id: Long, what: String, open: Boolean = false) = PendingIntent.getBroadcast(c, id.toInt(), Intent(c, PostReceiver::class.java).setAction(what).setData(Uri.parse("letter:$id")), (if (open) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE) or PendingIntent.FLAG_UPDATE_CURRENT)

    fun letter(c: Context, b: Box, l: Letter) = ready(c).notify(MAIL, l.id.toInt(), Notification.Builder(c, MAIL).setSmallIcon(R.drawable.mail).setCategory(Notification.CATEGORY_EMAIL)
        .setContentTitle(l.who.called).setContentText(l.titled).setStyle(Notification.BigTextStyle().bigText(if (l.brief.isEmpty()) l.titled else "${l.titled}\n${l.brief}")).setSubText(b.label).setWhen(l.time).setShowWhen(true)
        .setLargeIcon(People.of(c, l.who.at)?.face).setContentIntent(open(c, l.id)).setAutoCancel(true)
        .addAction(Notification.Action.Builder(null as Icon?, "Reply", back(c, l.id, "reply", true)).addRemoteInput(RemoteInput.Builder(SAY).setLabel("Reply").build()).setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY).build())
        .addAction(Notification.Action.Builder(null as Icon?, "Mark Read", back(c, l.id, "read")).setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build())
        .addAction(Notification.Action.Builder(null as Icon?, "Delete", back(c, l.id, "delete")).setSemanticAction(Notification.Action.SEMANTIC_ACTION_DELETE).build()).build())

    fun failed(c: Context) = ready(c).notify("mail failed", 0, Notification.Builder(c, MAIL).setSmallIcon(R.drawable.mail).setContentTitle("Email Not Sent").setContentText("Open it to send it again").setAutoCancel(true)
        .setContentIntent(PendingIntent.getActivity(c, 0, homeIntent(c).putExtra("talk", "mail"), PendingIntent.FLAG_IMMUTABLE)).build())
    fun gone(c: Context, id: Long) = c.getSystemService(NotificationManager::class.java).cancel(MAIL, id.toInt())

    fun act(c: Context, i: Intent, done: BroadcastReceiver.PendingResult) { Desk.work.execute { try {
        Post.start(c); val s = Letters.of(c); val l = i.data?.schemeSpecificPart?.toLongOrNull()?.let(s::letter)
        if (l != null) when (i.action) {
            "read" -> Post.seen(listOf(l), true)
            "delete" -> Post.delete(listOf(l))
            "reply" -> RemoteInput.getResultsFromIntent(i)?.getCharSequence(SAY)?.toString()?.let { Post.write(l.box, Answer.short(c, l, it), false, answers = l); Post.seen(listOf(l), true); gone(c, l.id) }
        }
    } finally { done.finish() } } }
}
