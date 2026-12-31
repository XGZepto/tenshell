package dev.tenshell.texts

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Telephony
import android.text.format.DateFormat
import dev.tenshell.hub.HubItems
import dev.tenshell.hub.HubPage
import dev.tenshell.hub.Notices
import dev.tenshell.hub.SmsTalk
import dev.tenshell.hub.Store
import dev.tenshell.hub.TalkPage
import dev.tenshell.hub.ToPage
import dev.tenshell.hub.People
import dev.tenshell.kit.Act
import dev.tenshell.kit.AppActivity
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Item
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import java.util.Date

/** The Text Messages app. */
class MessagesActivity : AppActivity() {
    override fun first() = MessagesPage(this)
    override fun asked(i: Intent) {
        val d = i.data
        val picture = if (i.action == Intent.ACTION_SEND) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else null; val words = i.getStringExtra("sms_body") ?: i.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        when {
            d?.scheme == "thread" -> { val id = d.schemeSpecificPart.toLongOrNull() ?: return; pages.popTo(pages.first); pages.push(TalkPage(this, SmsTalk.of(this, id))) }
            d != null -> {
                val to = d.schemeSpecificPart.substringBefore('?').split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
                val body = words.ifEmpty { d.toString().substringAfter("body=", "").substringBefore('&').let(Uri::decode) }
                pages.popTo(pages.first); pages.push(if (to.isEmpty()) ToPage(this, body) else TalkPage(this, SmsTalk.to(this, to), body))
            }
            i.action == Intent.ACTION_SEND || i.action == Intent.ACTION_SEND_MULTIPLE -> {
                val l = listOfNotNull(picture) + if (i.action == Intent.ACTION_SEND_MULTIPLE) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty() else emptyList()
                dev.tenshell.kit.Desk.work.execute { val k = l.mapNotNull { dev.tenshell.hub.Attached.keep(this, it) }; runOnUiThread { pages.push(ToPage(this, words, k)) } }
            }
        }
    }
}

class MessagesPage(context: Context) : ListPage(context) {
    override val name = "Text Messages"
    override val empty = "No conversations"
    private var all = listOf<SmsTalk.Companion.Thread>()
    private val watch = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) = load() }
    init {
        foot.set { start = Foot.Start.NONE; main = Act("Compose", "note-pencil") { pages.push(ToPage(context)) }; right = Act("Search", "magnifying-glass") { search(true) }; dots = true; onDots = { pages.menu() } }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); context.contentResolver.registerContentObserver(Telephony.MmsSms.CONTENT_URI, true, watch) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); context.contentResolver.unregisterContentObserver(watch) }
    override fun came() = load()
    private fun load() = Desk.work.execute { val l = try { SmsTalk.all(context) } catch (e: Exception) { emptyList() }; val d = Store.of(context).drafts(); post { all = l; drafts = d; list() } }
    private var drafts = mapOf<String, dev.tenshell.hub.Draft>()
    override fun searched(words: String) = list()

    private fun list() {
        val q = words.lowercase(); val out = ArrayList<Row>(); var day = ""
        val format = DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMMyyyy"); val hour = DateFormat.getTimeFormat(context)
        for (t in all) {
            val name = t.numbers.joinToString(", ") { People.name(context, it) }.ifEmpty { "Unknown" }
            if (q.isNotEmpty() && !name.lowercase().contains(q) && !t.text.lowercase().contains(q) && t.numbers.none { it.contains(q) }) continue
            val d = DateFormat.format(format, Date(t.time)).toString(); if (d != day) { out += Band(d); day = d }
            out += Item("sms${t.id}", "chat-circle-text-fill", if (t.unread > 0) HubItems.BLUE else HubPage.GREY, name, drafts["sms${t.id}"]?.brief ?: t.text, hour.format(Date(t.time)), t.unread > 0,
                t.numbers.singleOrNull()?.let { People.of(context, it)?.face }, count = t.unread, alert = t.failed, marks = if (t.files) listOf("paperclip") else emptyList(), held = { acts(t) }) { open(t) }
        }
        show(out)
    }
    private fun open(t: SmsTalk.Companion.Thread) = pages.push(TalkPage(context, SmsTalk(context, t.id, t.numbers)))
    private fun acts(t: SmsTalk.Companion.Thread) = buildList {
        add(Act("Reply", "arrow-bend-up-left", "R") { open(t) })
        t.numbers.singleOrNull()?.let { n -> add(Act("Call", "phone", "L") { HubPage.call(context, n) }); add(Act("Copy Number", "copy") { Notices.copy(context, n); pages.toast.say("Copied") }) }
        add(Act(if (t.unread > 0) "Mark Read" else "Mark Unread", if (t.unread > 0) "envelope-open" else "envelope-simple", "K") { mark(listOf(t), t.unread > 0) })
        add(Act("Select More", "list-checks") { selectMore("sms${t.id}") })
        add(Act("Delete", "trash", "Del", last = true) { ask(listOf(t)) })
    }
    override fun acts() = listOf(Act("Compose", "note-pencil", "C") { pages.push(ToPage(context)) }, Act("Search", "magnifying-glass", "S") { search(true) }, Act("Select More", "list-checks", on = rows.isNotEmpty()) { selectMore(null) })
    override fun picked(keys: Set<String>): List<Act> {
        fun l() = all.filter { "sms${it.id}" in keys }
        return listOf(Act("Mark Read", "envelope-open", on = keys.isNotEmpty()) { mark(l(), true) }, Act("Mark Unread", "envelope-simple", on = keys.isNotEmpty()) { mark(l(), false) }, Act("Delete", "trash", "Del", keys.isNotEmpty(), true) { ask(l()) })
    }
    override fun erase(key: String) = ask(all.filter { "sms${it.id}" == key })
    private fun mark(l: List<SmsTalk.Companion.Thread>, read: Boolean) = Desk.work.execute { for (t in l) if (read) SmsTalk(context, t.id, t.numbers).read() else SmsTalk.unread(context, t.id) }
    private fun ask(l: List<SmsTalk.Companion.Thread>) = pages.dialog.ask("Delete", if (l.size == 1) "Delete this conversation?" else "Delete ${l.size} conversations?", Act("Cancel") {}, Act("Delete") {
        for (t in l) fold("sms${t.id}") {}
        Desk.work.execute { for (t in l) context.contentResolver.delete(android.content.ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, t.id), null, null) }
    })
}
