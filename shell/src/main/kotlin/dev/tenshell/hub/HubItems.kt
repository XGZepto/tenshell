package dev.tenshell.hub

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.tenshell.system.AppLift
import dev.tenshell.system.Go
import dev.tenshell.system.TAG

enum class Kind { MESSAGE, CALL, NOTICE }

class HubItem(
    val key: String, val kind: Kind, val icon: String, val title: String, val text: String,
    val time: Long, val unread: Boolean, val packageName: String?,
    val open: (Bundle?) -> Unit, val remove: (() -> Unit)?,
)

/** Everything that came in: texts by conversation, calls, and what the apps have to say. Newest first. */
class HubItems(private val context: Context, private val changed: () -> Unit) {
    var all = listOf<HubItem>(); private set
    private val main = Handler(Looper.getMainLooper())
    private val names = HashMap<String, String>()
    private val load = Runnable { AppLift.work.execute { val list = read(); main.post { all = list; changed() } } }

    init {
        val watch = object : ContentObserver(main) { override fun onChange(self: Boolean) = soon() }
        for (uri in listOf(Telephony.MmsSms.CONTENT_URI, CallLog.Calls.CONTENT_URI, ContactsContract.Contacts.CONTENT_URI))
            context.contentResolver.registerContentObserver(uri, true, watch)
        Notices.changed = ::soon
        soon()
    }

    /** One entry an app with news, newest first: its icon and how many. */
    fun stacks(): List<Pair<String, Int>> = all.filter { it.unread }.groupBy { it.packageName ?: it.kind.name }.values.map { it[0].icon to it.size }.take(5)

    fun soon() { main.removeCallbacks(load); main.postDelayed(load, 60) }

    private fun read(): List<HubItem> {
        names.clear()
        val texts = part("texts", ::texts); val calls = part("calls", ::calls)
        val sms = Telephony.Sms.getDefaultSmsPackage(context)
        val told = Notices.active().filter { n ->
            // Texts and missed calls are here already, from where they are kept.
            !(n.packageName == sms && texts.isNotEmpty()) && n.notification.category != Notification.CATEGORY_MISSED_CALL
        }.mapNotNull(::notice)
        Log.i(TAG, "hub: ${texts.size} talks, ${calls.size} calls, ${told.size} notices")
        return (texts + calls + told).sortedByDescending { it.time }
    }

    private fun part(what: String, read: () -> List<HubItem>) = try { read() } catch (e: Exception) { Log.w(TAG, what, e); emptyList() }

    private fun texts(): List<HubItem> {
        class Talk(val who: String, val text: String, val time: Long, var unread: Boolean)
        val talks = LinkedHashMap<Long, Talk>()
        context.contentResolver.query(
            Telephony.Sms.CONTENT_URI, arrayOf("thread_id", "address", "body", "date", "read", "type"), null, null, "date DESC",
        )?.use { c ->
            while (c.moveToNext() && c.position < 1000) {
                val fresh = c.getInt(4) == 0 && c.getInt(5) == Telephony.Sms.MESSAGE_TYPE_INBOX
                val t = talks.getOrPut(c.getLong(0)) { Talk(c.getString(1) ?: "", c.getString(2) ?: "", c.getLong(3), false) }
                if (fresh) t.unread = true
            }
        }
        return talks.map { (id, t) ->
            HubItem("sms$id", Kind.MESSAGE, "chat-circle-text-fill", name(t.who), t.text, t.time, t.unread, null, { o ->
                start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", t.who, null)), o)
            }, null)
        }
    }

    private fun calls(): List<HubItem> {
        val list = ArrayList<HubItem>()
        context.contentResolver.query(
            CallLog.Calls.CONTENT_URI, arrayOf("_id", "number", "type", "date", "new", "name"), null, null, "date DESC",
        )?.use { c ->
            while (c.moveToNext() && list.size < 60) {
                val number = c.getString(1) ?: ""; val type = c.getInt(2)
                val missed = type == CallLog.Calls.MISSED_TYPE
                val (icon, text) = when {
                    missed -> "phone-x-fill" to "Missed Call"
                    type == CallLog.Calls.OUTGOING_TYPE -> "phone-outgoing-fill" to "Outgoing Call"
                    type == CallLog.Calls.REJECTED_TYPE -> "phone-x-fill" to "Ignored Call"
                    else -> "phone-incoming-fill" to "Incoming Call"
                }
                val id = c.getLong(0)
                list += HubItem("call$id", Kind.CALL, icon, c.getString(5)?.ifEmpty { null } ?: name(number), text, c.getLong(3), missed && c.getInt(4) == 1, null, { o ->
                    start(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)), o)
                }, null)
            }
        }
        return list
    }

    private fun notice(n: StatusBarNotification): HubItem? {
        val x = n.notification.extras
        val title = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (x.getCharSequence(Notification.EXTRA_TEXT) ?: x.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString().orEmpty()
        if (title.isEmpty() && text.isEmpty()) return null
        val icon = when (n.notification.category) {
            Notification.CATEGORY_EMAIL -> "envelope-fill"
            Notification.CATEGORY_MESSAGE -> "chat-circle-text-fill"
            else -> "bell-fill"
        }
        val app = try { context.packageManager.run { getApplicationLabel(getApplicationInfo(n.packageName, 0)) }.toString() } catch (e: Exception) { n.packageName }
        return HubItem(n.key, if (n.notification.category == Notification.CATEGORY_MESSAGE) Kind.MESSAGE else Kind.NOTICE, icon,
            title.ifEmpty { app }, text.replace('\n', ' ').ifEmpty { app }, n.postTime, true, n.packageName, { o ->
                val go = n.notification.contentIntent
                try { if (go != null) go.send(context, 0, null, null, null, null, o ?: Go.plain()) else context.packageManager.getLaunchIntentForPackage(n.packageName)?.let { start(it, o) } }
                catch (e: PendingIntent.CanceledException) { Log.w(TAG, "notice", e) }
                if (n.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) Notices.remove(n.key)
            }, { Notices.remove(n.key) })
    }

    private fun start(intent: Intent, options: Bundle?) = try { context.startActivity(intent, options ?: Go.plain()) } catch (e: Exception) { Log.w(TAG, "open", e); Unit }

    private fun name(number: String): String = names.getOrPut(number) {
        if (number.isEmpty()) return@getOrPut "Private Number"
        try {
            context.contentResolver.query(Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), arrayOf("display_name"), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (e: Exception) { null } ?: number
    }
}
