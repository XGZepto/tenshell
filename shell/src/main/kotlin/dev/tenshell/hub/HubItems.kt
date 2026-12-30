package dev.tenshell.hub

import android.app.Notification
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.tenshell.phone.Lines
import dev.tenshell.system.TAG
import java.util.concurrent.Executors

enum class Kind { TEXT, TALK, MAIL, CALL, NOTICE }

/** One thing in the Hub. [whose]: "text", "call", or the app it came through. */
class HubItem(
    val key: String, val kind: Kind, val whose: String, val icon: String, val glyph: Bitmap?, val ink: Int, val title: String, val text: String,
    val time: Long, val fresh: Int, val who: String, val dear: Boolean, val files: Boolean = false, val code: String? = null, val failed: Boolean = false,
    val numbers: List<String> = emptyList(), val kept: Store.Kept? = null, val note: StatusBarNotification? = null, val id: Long = 0, val colour: Int = 0,
) {
    val unread get() = fresh > 0
    fun talk(c: Context): Talk? = when (kind) { Kind.TEXT -> SmsTalk(c, id, numbers); Kind.TALK, Kind.MAIL -> AppTalk(c, kept!!); else -> null }

    /** Not for the main thread. */
    fun read(c: Context, yes: Boolean) {
        when (kind) {
            Kind.TEXT -> if (yes) talk(c)!!.read() else SmsTalk.unread(c, id)
            Kind.TALK, Kind.MAIL -> if (yes) talk(c)!!.read() else Store.of(c).fresh(key, 1)
            Kind.CALL -> c.contentResolver.update(ContentUris.withAppendedId(CallLog.Calls.CONTENT_URI, id), ContentValues().apply { put("new", if (yes) 0 else 1); put("is_read", if (yes) 1 else 0) }, null, null)
            Kind.NOTICE -> if (yes) seen += note!!.key else seen -= note!!.key
        }
    }
    fun drop(c: Context) {
        when (kind) {
            Kind.TEXT -> { c.contentResolver.delete(ContentUris.withAppendedId(Telephony.Threads.CONTENT_URI, id), null, null); Store.of(c).draft(key, "") }
            Kind.TALK, Kind.MAIL -> { Notices.forTalk(key)?.let { Notices.remove(it.key) }; Store.of(c).drop(key) }
            Kind.CALL -> c.contentResolver.delete(ContentUris.withAppendedId(CallLog.Calls.CONTENT_URI, id), null, null)
            Kind.NOTICE -> Notices.remove(note!!.key)
        }
    }

    companion object { val seen: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet<String>()) }
}

/** Everything that came in: texts by conversation, calls, what other apps' people wrote, and what the apps have to say. Newest first. */
class HubItems(private val context: Context, private val changed: () -> Unit) {
    var all = listOf<HubItem>(); private set
    private val main = Handler(Looper.getMainLooper())
    /** What goes on now. */
    var going = listOf<Going>(); private set
    private var call: Any? = null
    private val desk = Executors.newSingleThreadExecutor()
    private val load = Runnable { desk.execute { val list = read(); val on = part("going") { Notices.going().sortedBy { it.key }.map { Going(context, it) } }; main.post { all = list; going = on; changed() } } }

    init {
        val watch = object : ContentObserver(main) { override fun onChange(self: Boolean) = soon() }
        for (uri in listOf(Telephony.MmsSms.CONTENT_URI, CallLog.Calls.CONTENT_URI, ContactsContract.Contacts.CONTENT_URI))
            context.contentResolver.registerContentObserver(uri, true, watch)
        Notices.changed += ::soon
        Lines.heard += { val now = Lines.front?.let { c -> Triple(c, Lines.held, Lines.talking) }; if (now != call) { call = now; changed() } }
        soon()
    }

    /** One entry an app with news, newest first: its icon and how many. */
    fun stacks(): List<Pair<String, Int>> = all.filter { it.unread }.groupBy { it.whose }.values.map { it[0].icon to it.sumOf { i -> i.fresh } }.take(5)

    fun soon() { main.removeCallbacks(load); main.postDelayed(load, 60) }

    private fun read(): List<HubItem> {
        val dear = Store.of(context).dear()
        fun dear(who: String, star: Boolean) = dear[who] ?: star
        val drafts = Store.of(context).drafts()
        val texts = part("texts") {
            SmsTalk.all(context).map { t ->
                val who = t.numbers.firstOrNull().orEmpty(); val one = People.of(context, who); val draft = drafts["sms${t.id}"]
                HubItem("sms${t.id}", Kind.TEXT, "text", if (t.failed) "warning-circle-fill" else "chat-circle-text-fill", null, if (t.failed) RED else BLUE,
                    t.numbers.joinToString(", ") { n -> People.name(context, n).let { if (t.numbers.size > 1) it.substringBefore(' ') else it } }.ifEmpty { "Unknown" },
                    if (draft != null) "Draft: $draft" else t.text, t.time, t.unread, who, dear(who, one?.dear == true), t.files, Notices.codeIn(t.text).takeIf { !t.mine }, t.failed, t.numbers, id = t.id)
            }
        }
        val calls = part("calls") { calls(::dear) }
        val talks = part("talks") {
            Store.of(context).talks().map { k ->
                val who = k.app + "|" + k.name
                HubItem(k.id, if (k.mail) Kind.MAIL else Kind.TALK, k.app, if (k.mail) if (k.fresh > 0) "envelope-fill" else "envelope-open-fill" else "chats-fill", if (k.mail) null else Glyphs.of(context, k.app), if (k.mail) GOLD else BLUE,
                    k.name, drafts[k.id]?.let { "Draft: $it" } ?: k.last.replace('\n', ' '), k.time, k.fresh, who, dear(who, false), k.picture, k.code, kept = k, colour = Glyphs.colour(context, k.app))
            }
        }
        val told = part("notices") {
            Notices.active().filter { n -> n.packageName != context.packageName && Notices.talkOf(n) == null && !Notices.isDue(n) && !(n.notification.category == Notification.CATEGORY_MISSED_CALL && calls.isNotEmpty()) }.mapNotNull(::notice)
        }
        HubItem.seen.retainAll(told.map { it.note!!.key }.toSet())
        return (texts + calls + talks + told).sortedByDescending { it.time }
    }

    private fun <T> part(what: String, read: () -> List<T>): List<T> = try { read() } catch (e: Exception) { Log.w(TAG, what, e); emptyList() }

    private fun calls(dear: (String, Boolean) -> Boolean): List<HubItem> {
        val list = ArrayList<HubItem>()
        context.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf("_id", "number", "type", "date", "new", "name"), null, null, "date DESC")?.use { c ->
            while (c.moveToNext() && list.size < 100) {
                val number = c.getString(1) ?: ""; val type = c.getInt(2); val missed = type == CallLog.Calls.MISSED_TYPE; val one = People.of(context, number)
                val (icon, text) = kind(type)
                list += HubItem("call${c.getLong(0)}", Kind.CALL, "call", icon, null, if (missed) RED else BLUE, one?.name ?: c.getString(5)?.ifEmpty { null } ?: People.name(context, number), text, c.getLong(3),
                    if (missed && c.getInt(4) == 1) 1 else 0, number, dear(number, one?.dear == true), numbers = listOf(number), id = c.getLong(0))
            }
        }
        return list
    }

    private fun notice(n: StatusBarNotification): HubItem? {
        val x = n.notification.extras
        val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (x.getCharSequence(Notification.EXTRA_TEXT) ?: x.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null
        val app = AppTalk.label(context, n.packageName)
        return HubItem(n.key, Kind.NOTICE, n.packageName, "bell-fill", Glyphs.of(context, n.packageName, n.notification.smallIcon), GOLD, title.ifEmpty { app }, text.replace('\n', ' ').ifEmpty { app },
            n.postTime, if (n.key in HubItem.seen) 0 else 1, n.packageName + "|", false, code = Notices.codeIn("$title $text"), note = n, colour = Glyphs.colour(context, n.packageName))
    }

    companion object {
        const val RED = 0xFFD9282D.toInt(); const val BLUE = 0xFF0092CC.toInt(); const val GOLD = 0xFFF5B800.toInt()
        fun kind(type: Int) = when (type) {
            CallLog.Calls.MISSED_TYPE -> "phone-x-fill" to "Missed Call"
            CallLog.Calls.OUTGOING_TYPE -> "phone-outgoing-fill" to "Outgoing Call"
            CallLog.Calls.REJECTED_TYPE -> "phone-x-fill" to "Ignored Call"
            CallLog.Calls.BLOCKED_TYPE -> "prohibit-fill" to "Blocked Call"
            CallLog.Calls.VOICEMAIL_TYPE -> "voicemail-fill" to "Voicemail"
            else -> "phone-incoming-fill" to "Incoming Call"
        }
    }
}
