package dev.tenshell.hub

import android.content.Context
import android.net.Uri
import android.service.notification.StatusBarNotification
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.system.Go

/** A conversation built from an app's notifications. Older messages are only in the app. */
class AppTalk(private val c: Context, private val k: Store.Kept) : Talk {
    override val key = k.id
    override val app = k.app
    override val name = k.name
    override val sub = label(c, k.app)
    override val face = k.face
    override val group = k.many
    val mail = k.mail
    private val store = Store.of(c)
    // The notification's actions keep working after it is removed.
    private val note: StatusBarNotification? get() = Notices.forTalk(key)?.also { held[key] = it } ?: held[key]

    override fun lines() = store.lines(key)
    override val canSend get() = note?.let { Notices.answer(it.notification) } != null
    override val hints get() = if (store.talk(key)?.mine != false) emptyList() else note?.let(Notices::hints).orEmpty()
    override var draft: Draft?
        get() = store.draft(key)
        set(t) = store.draft(key, t)

    override fun send(text: String, files: List<Uri>): String? {
        val n = note ?: return "Open ${sub} to reply"
        val now = System.currentTimeMillis()
        if (!Notices.say(c, n, text)) return "Open ${sub} to reply"
        store.add(key, true, "", text, now, State.SENT, null)
        store.put(key, k.app, k.name, k.many, k.mail, null, now, null); store.fresh(key, 0)
        return null
    }
    override fun drop(line: Line) { store.dropLine(line.id) }
    /** Marks it read here and in the app, if the app supports that, and removes the notification. */
    override fun read() {
        store.fresh(key, 0)
        val n = Notices.forTalk(key) ?: return
        held[key] = n
        n.notification.actions.orEmpty().firstOrNull { it.semanticAction == android.app.Notification.Action.SEMANTIC_ACTION_MARK_AS_READ }?.let { Notices.fire(c, it.actionIntent) }
        Notices.remove(n.key)
    }
    override fun acts(): List<Act> = listOf(Act("Open in $sub", "arrow-square-out", "O") { title() }) + note?.let { Notices.acts(c, it) }.orEmpty()
    override fun title() {
        if (!Notices.fire(c, note?.notification?.contentIntent)) c.packageManager.getLaunchIntentForPackage(k.app)?.let { c.startActivity(it, Go.plain()) }
    }

    /** A mail notification holds only the start of the email, so the full email is read in the app. */
    fun letter() { title(); Desk.work.execute { read() } }

    companion object {
        private val held = HashMap<String, StatusBarNotification>()
        fun label(c: Context, app: String) = try { c.packageManager.run { getApplicationLabel(getApplicationInfo(app, 0)) }.toString() } catch (e: Exception) { app }
    }
}
