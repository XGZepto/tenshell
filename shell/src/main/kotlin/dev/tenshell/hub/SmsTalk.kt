package dev.tenshell.hub

import android.app.PendingIntent
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.TelephonyManager
import dev.tenshell.kit.Act
import dev.tenshell.system.Go
import dev.tenshell.texts.Mms
import dev.tenshell.texts.SentReceiver
import dev.tenshell.texts.Told

/** A text and picture message conversation with one or more numbers, stored by Android. */
class SmsTalk(private val c: Context, val thread: Long, val numbers: List<String>) : Talk {
    override val key = "sms$thread"
    override val app: String? = null
    override val group = numbers.size > 1
    private val one = numbers.singleOrNull()?.let { People.of(c, it) }
    override val name = numbers.joinToString(", ") { n -> People.name(c, n).let { if (group) it.substringBefore(' ') else it } }
    override val sub = if (group) "${numbers.size} people" else if (one != null) People.nice(numbers.first()) else ""
    override val face = one?.face
    override val hints = emptyList<String>()
    override val canSend = true
    override val canAttach = true
    override val people = numbers
    override var draft: Draft?
        get() = Store.of(c).draft(key)
        set(d) = Store.of(c).draft(key, d?.let { Draft(it.text, it.files, numbers, it.time) })

    override fun lines(): List<Line> {
        if (thread <= 0) return emptyList()
        val list = ArrayList<Line>()
        c.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("_id", "address", "body", "date", "type", "status", "read"), "thread_id=$thread AND type!=3", null, "date DESC LIMIT 400")?.use { q ->
            while (q.moveToNext()) {
                val type = q.getInt(4); val mine = type != Telephony.Sms.MESSAGE_TYPE_INBOX
                val state = when {
                    !mine -> State.NONE
                    type == Telephony.Sms.MESSAGE_TYPE_FAILED -> State.FAILED
                    type == Telephony.Sms.MESSAGE_TYPE_OUTBOX || type == Telephony.Sms.MESSAGE_TYPE_QUEUED -> State.SENDING
                    q.getInt(5) == Telephony.Sms.STATUS_COMPLETE -> State.DELIVERED
                    else -> State.SENT
                }
                val from = q.getString(1).orEmpty()
                list += Line(q.getLong(0), mine, if (mine) "" else People.name(c, from), q.getString(2).orEmpty(), q.getLong(3), state, face = if (mine) null else People.of(c, from)?.face, fresh = !mine && q.getInt(6) == 0)
            }
        }
        list += Mms.lines(c, thread)
        return list.sortedBy { it.time }
    }

    override fun send(text: String, files: List<Uri>): String? {
        val sim = c.getSystemService(TelephonyManager::class.java).simState
        if (sim == TelephonyManager.SIM_STATE_ABSENT) return "Insert a SIM card to send"
        if (files.isNotEmpty() || group) return Mms.send(c, thread, numbers, text, files)
        return try { sms(c, thread, numbers.first(), text); null } catch (e: Exception) { "Not sent" }
    }

    override fun again(line: Line) { drop(line); send(line.text, line.bits.map { it.at }) }
    override fun fetch(line: Line) = Mms.fetch(c, -line.id)
    override fun drop(line: Line) { c.contentResolver.delete(if (line.id < 0) ContentUris.withAppendedId(Telephony.Mms.CONTENT_URI, -line.id) else ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, line.id), null, null) }

    override fun read() {
        val v = ContentValues().apply { put("read", 1); put("seen", 1) }
        try {
            c.contentResolver.update(Telephony.Sms.CONTENT_URI, v, "thread_id=$thread AND read=0", null)
            c.contentResolver.update(Telephony.Mms.CONTENT_URI, v, "thread_id=$thread AND read=0", null)
        } catch (e: SecurityException) {}
        Told.read(c, thread)
    }

    override fun acts(): List<Act> = buildList {
        if (!group) add(Act("Call", "phone", "L") { dev.tenshell.phone.Dial.call(c, numbers.first()) })
        if (!group) add(if (one != null) Act("View Contact", "contact-open") { title() } else Act("Add to Contacts", "contact-add") { title() })
        if (!group) add(Act("Copy Number", "copy") { Notices.copy(c, numbers.first()) })
    }
    override fun title() {
        val n = numbers.singleOrNull() ?: return
        val i = if (one != null) Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, one.id))
        else Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ContactsContract.Intents.Insert.PHONE, n)
        c.startActivity(i, Go.plain())
    }

    companion object {
        /** Sends a text and saves it in Android's message database. */
        fun sms(c: Context, thread: Long, to: String, text: String) {
            val uri = c.contentResolver.insert(Telephony.Sms.CONTENT_URI, ContentValues().apply {
                put("address", to); put("body", text); put("type", Telephony.Sms.MESSAGE_TYPE_OUTBOX); put("read", 1); put("seen", 1); put("date", System.currentTimeMillis()); if (thread > 0) put("thread_id", thread)
            })
            val m = c.getSystemService(SmsManager::class.java)
            val parts = m.divideMessage(text)
            fun back(what: String, n: Int) = PendingIntent.getBroadcast(c, n, Intent(c, SentReceiver::class.java).setAction(what).setData(uri), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            // Delivery is reported by the last part only.
            m.sendMultipartTextMessage(to, null, parts, ArrayList(List(parts.size) { back("sent", it) }), ArrayList(List(parts.size) { if (it == parts.size - 1) back("delivered", 1000) else null }))
        }

        fun to(c: Context, numbers: List<String>) = SmsTalk(c, Telephony.Threads.getOrCreateThreadId(c, numbers.toSet()), numbers)
        fun of(c: Context, thread: Long) = SmsTalk(c, thread, numbers(c, thread))

        private fun numbers(c: Context, thread: Long): List<String> {
            val ids = c.contentResolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("recipient_ids"), "_id=$thread", null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
            return ids.split(' ').filter { it.isNotBlank() }.mapNotNull { id ->
                c.contentResolver.query(Uri.parse("content://mms-sms/canonical-address/$id"), null, null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }
        }

        fun unread(c: Context, thread: Long) {
            val last = c.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("_id"), "thread_id=$thread AND type=1", null, "date DESC LIMIT 1")?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: return
            c.contentResolver.update(ContentUris.withAppendedId(Telephony.Sms.CONTENT_URI, last), ContentValues().apply { put("read", 0) }, null, null)
        }

        class Thread(val id: Long, val numbers: List<String>, val text: String, val time: Long, val unread: Int, val files: Boolean, val mine: Boolean, val failed: Boolean)

        /** All conversations, newest first. */
        fun all(c: Context): List<Thread> {
            val list = ArrayList<Thread>(); val drafts = Store.of(c).drafts().filterKeys { it.startsWith("sms") }
            c.contentResolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), arrayOf("_id", "recipient_ids", "snippet", "date", "read", "has_attachment", "error", "message_count"), null, null, "date DESC LIMIT 200")?.use { q ->
                while (q.moveToNext()) {
                    if (q.getInt(7) == 0) continue
                    val id = q.getLong(0)
                    val last = c.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("body", "date", "type"), "thread_id=$id AND type!=3", null, "date DESC LIMIT 1")?.use { if (it.moveToFirst()) Triple(it.getString(0).orEmpty(), it.getLong(1), it.getInt(2)) else null }
                    val mms = Mms.last(c, id)
                    val unread = if (q.getInt(4) == 1) 0 else c.contentResolver.query(Telephony.Sms.CONTENT_URI, arrayOf("_id"), "thread_id=$id AND read=0", null, null)?.use { it.count }?.coerceAtLeast(1) ?: 1
                    val new = if (mms != null && (last == null || mms.time > last.second)) mms else null
                    list += Thread(id, numbers(c, id), new?.let { it.text.ifEmpty { if (it.waits) "Message not downloaded" else "Picture" } } ?: last?.first ?: q.getString(2).orEmpty(), new?.time ?: last?.second ?: q.getLong(3), unread, q.getInt(5) == 1,
                        new?.mine ?: ((last?.third ?: 1) != 1), last?.third == Telephony.Sms.MESSAGE_TYPE_FAILED)
                }
            }
            // Conversations that only have a draft.
            for ((k, d) in drafts) if (d.to.isNotEmpty() && list.none { "sms${it.id}" == k }) {
                val id = Telephony.Threads.getOrCreateThreadId(c, d.to.toSet()); if ("sms$id" != k) { Store.of(c).draft(k, null); Store.of(c).draft("sms$id", d) }
                if (list.none { it.id == id }) list += Thread(id, d.to, d.brief, d.time, 0, d.files.isNotEmpty(), true, false)
            }
            return list.sortedByDescending { it.time }
        }
    }
}
