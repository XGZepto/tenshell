package dev.tenshell.hub

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.system.Go
import dev.tenshell.system.Lamp
import dev.tenshell.system.ShellService
import dev.tenshell.system.TAG
import java.io.File

/** Listens to app notifications. Messages among them are saved as conversations. */
class Notices : NotificationListenerService() {
    override fun onListenerConnected() { live = this; Desk.work.execute { try { activeNotifications?.forEach { note(it, true) } } catch (e: RuntimeException) { Log.w(TAG, "notices", e) }; news() } }
    override fun onListenerDisconnected() { live = null }

    override fun onNotificationPosted(n: StatusBarNotification) = Desk.work.execute {
        val told = try { note(n, false) } catch (e: Exception) { Log.w(TAG, "notice", e); false }
        news()
        val rank = Ranking(); val loud = currentRanking.getRanking(n.key, rank) && rank.importance >= 4 && !rank.isSuspended && rank.matchesInterruptionFilter()
        val once = n.notification.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0 && !told
        if (loud && !once && plain(n) && !isDue(n)) mainExecutor.execute { ShellService.preview?.show(n) }
    }

    override fun onNotificationRemoved(n: StatusBarNotification, ranking: RankingMap, reason: Int) = Desk.work.execute {
        // A notification dismissed in the app marks the conversation read. Our own dismissals already did.
        if (reason != REASON_LISTENER_CANCEL) talkOf(n)?.let { Store.of(this).fresh(it, 0) }
        news(); mainExecutor.execute { ShellService.preview?.gone(n.key) }
    }

    private fun news() { changed.toList().forEach { it() }; mainExecutor.execute { ShellService.cover?.notes(); ShellService.reminder?.look() } }

    /** Saves a message and returns true if it was new. */
    private fun note(n: StatusBarNotification, old: Boolean): Boolean {
        val id = talkOf(n) ?: return false
        val x = n.notification.extras; val store = Store.of(this); val mail = n.notification.category == Notification.CATEGORY_EMAIL
        val name = nameOf(n); val own = x.getString(Notification.EXTRA_SELF_DISPLAY_NAME)
        val style = messages(n); val many = x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) && style.mapNotNull { it.senderPerson?.name?.toString() }.isNotEmpty()
        var fresh = 0; var time = 0L; var code: String? = null
        fun put(mine: Boolean, who: String, body: String, at: Long, picture: String?) {
            time = maxOf(time, at)
            if (body.isBlank() && picture == null) return
            if (mine && store.echoed(id, body, at)) return
            if (store.add(id, mine, who, body, at, if (mine) State.SENT else State.NONE, picture)) { if (!mine) { fresh++; code = codeIn(body) } else fresh = 0 }
        }
        if (style.isNotEmpty()) for (m in style) {
            val who = m.senderPerson?.name?.toString() ?: m.sender?.toString()
            put(who == null || who == own, who.orEmpty(), m.text?.toString().orEmpty(), m.timestamp, m.dataUri?.takeIf { m.dataMimeType?.startsWith("image/") == true }?.let { keep(it, id, m.timestamp) })
        } else {
            val text = (if (mail) x.getCharSequence(Notification.EXTRA_BIG_TEXT) else null) ?: x.getCharSequence(Notification.EXTRA_TEXT) ?: x.getCharSequence(Notification.EXTRA_BIG_TEXT)
            put(false, name, text?.toString().orEmpty(), n.notification.`when`.takeIf { it > 0 } ?: n.postTime, null)
        }
        if (time == 0L) return false
        Glyphs.of(this, n.packageName, n.notification.smallIcon); Glyphs.colour(this, n.packageName, n.notification.color)
        val face = (n.notification.getLargeIcon() ?: style.lastOrNull { it.senderPerson?.icon != null }?.senderPerson?.icon)?.let(::draw)
        if (many) for (p in style.mapNotNull { it.senderPerson }.distinctBy { it.name?.toString() }) p.icon?.let(::draw)?.let { store.face(id, p.name.toString(), it) }
        store.put(id, n.packageName, name, many, mail, face, time, code ?: store.talk(id)?.code?.takeIf { fresh == 0 })
        if (fresh > 0 && !(old && store.lines(id).size > fresh)) store.fresh(id, fresh)
        return fresh > 0
    }

    private fun draw(i: Icon): Bitmap? = try { i.loadDrawable(this)?.let { d -> Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888).also { b -> d.setBounds(0, 0, 144, 144); d.draw(Canvas(b)) } } } catch (e: Exception) { null }

    /** The app's picture can only be read while the notification exists, so a copy is saved. */
    private fun keep(uri: Uri, id: String, time: Long): String? = try {
        val f = File(File(filesDir, "pictures").apply { mkdirs() }, "${id.hashCode()}-$time")
        if (!f.exists()) contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
        Uri.fromFile(f).toString()
    } catch (e: Exception) { null }

    companion object {
        private var live: Notices? = null
        val changed = HashSet<() -> Unit>()

        private fun all(): List<StatusBarNotification> = try { live?.activeNotifications?.toList() } catch (e: RuntimeException) { null } ?: emptyList()
        /** A real notification, not a group summary or an ongoing status. */
        fun plain(n: StatusBarNotification) = n.notification.channelId != Lamp.CHANNEL && !n.isOngoing && n.notification.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_FOREGROUND_SERVICE) == 0 && n.packageName != "com.android.systemui" && !dull(n)
        /** Android's own system notices. */
        private fun dull(n: StatusBarNotification) = n.packageName == "android" && n.notification.category in setOf(null, Notification.CATEGORY_SYSTEM, Notification.CATEGORY_STATUS)
        fun active() = all().filter(::plain)
        /** Ongoing items, such as a download, navigation or a timer. */
        fun going() = all().filter { (it.isOngoing || it.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) && it.packageName != "android" && (it.packageName != "com.android.systemui" || "screen_record" in it.notification.channelId.orEmpty()) && (it.packageName != "dev.tenshell" || it.notification.channelId == "timer") && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 && it.notification.category !in setOf(Notification.CATEGORY_CALL, Notification.CATEGORY_TRANSPORT) && !it.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) && !isDue(it) }
        /** A ringing alarm or a starting event, which needs a response. */
        fun isDue(n: StatusBarNotification) = n.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 && (n.packageName in clocks && importance(n) >= 4) || n.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 && when (n.notification.category) {
            Notification.CATEGORY_ALARM -> n.notification.fullScreenIntent != null || n.notification.actions.orEmpty().any { a -> a.title?.toString()?.lowercase()?.let { "dismiss" in it || "stop" in it } == true } && importance(n) >= 4
            Notification.CATEGORY_REMINDER, Notification.CATEGORY_EVENT -> n.packageName !in clocks && !n.isOngoing && importance(n) >= 3
            else -> n.packageName in calendars && !n.isOngoing && importance(n) >= 3
        }
        /** Not every calendar app marks its notifications as events. Ours does, and its other notifications are not events. */
        private val calendars by lazy { live?.packageManager?.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALENDAR), 0)?.map { it.activityInfo.packageName }?.toSet().orEmpty() - "dev.tenshell" }
        /** Clock apps also announce upcoming and snoozed alarms. Those only go to the Hub. */
        private val clocks by lazy { live?.packageManager?.queryIntentActivities(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS), 0)?.map { it.activityInfo.packageName }?.toSet().orEmpty() - "dev.tenshell" }
        fun due() = all().filter(::isDue)
        private fun importance(n: StatusBarNotification) = Ranking().let { r -> if (live?.currentRanking?.getRanking(n.key, r) == true) r.importance else 0 }
        fun later(key: String, ms: Long) { try { live?.snoozeNotification(key, ms) } catch (e: RuntimeException) { Log.w(TAG, "snooze", e) } }
        fun find(key: String) = all().firstOrNull { it.key == key }
        fun remove(key: String) { live?.cancelNotification(key) }

        private fun messages(n: StatusBarNotification): List<Notification.MessagingStyle.Message> {
            val x = n.notification.extras; val c = android.os.Parcelable::class.java
            return Notification.MessagingStyle.Message.getMessagesFromBundleArray(x.getParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES, c)) +
                Notification.MessagingStyle.Message.getMessagesFromBundleArray(x.getParcelableArray(Notification.EXTRA_MESSAGES, c))
        }

        fun answer(n: Notification): Pair<Notification.Action, RemoteInput>? {
            for (a in n.actions.orEmpty()) a.remoteInputs?.firstOrNull { it.allowFreeFormInput }?.let { return a to it }
            return null
        }

        /** The conversation a notification belongs to, or null if it is not a message. */
        fun talkOf(n: StatusBarNotification): String? {
            val x = n.notification.extras; val c = n.notification.category
            if (!plain(n) || n.packageName == "dev.tenshell") return null
            val style = x.containsKey(Notification.EXTRA_MESSAGES)
            if (!style && c != Notification.CATEGORY_EMAIL && !(c == Notification.CATEGORY_MESSAGE && x.getCharSequence(Notification.EXTRA_TITLE) != null)) return null
            return n.packageName + "|" + (n.notification.shortcutId ?: nameOf(n))
        }

        private fun nameOf(n: StatusBarNotification): String {
            val x = n.notification.extras
            return (x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: messages(n).lastOrNull { it.senderPerson != null }?.senderPerson?.name ?: x.getCharSequence(Notification.EXTRA_TITLE))?.toString().orEmpty()
        }

        fun forTalk(id: String) = active().filter { talkOf(it) == id }.maxByOrNull { it.postTime }

        /** A verification code that can be typed somewhere else. */
        fun codeIn(text: String): String? {
            if (!Regex("(?i)\\b(code|otp|pin|passcode|verification|verify|password|one[- ]time|2fa|token)\\b|验证码|驗證碼|代码|kod|c[oó]digo|codice").containsMatchIn(text)) return null
            return Regex("(?<![\\d+$€£.,/-])(\\d{3}[- ]\\d{3}|\\d{4,8}|[A-Z0-9]{2,}-[A-Z0-9]{4,8})(?![\\d%/]|[.,]\\d)").findAll(text).map { it.value }.firstOrNull { v -> v.any(Char::isDigit) }?.let { v -> if (v.matches(Regex("\\d{3}[- ]\\d{3}"))) v.filter(Char::isDigit) else v.substringAfter('-') }
        }

        fun copy(c: Context, text: String) = c.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", text))

        fun fire(c: Context, p: PendingIntent?, fill: Intent? = null): Boolean = try { p?.send(c, 0, fill, null, null, null, Go.plain()); p != null } catch (e: PendingIntent.CanceledException) { false }

        /** The app's own notification actions, except reply. */
        fun acts(c: Context, n: StatusBarNotification): List<Act> = n.notification.actions.orEmpty().filter { it.remoteInputs.isNullOrEmpty() && !it.title.isNullOrBlank() }.map { a ->
            Act(a.title.toString(), iconFor(a)) { fire(c, a.actionIntent) }
        }

        private fun iconFor(a: Notification.Action): String {
            val t = a.title.toString().lowercase()
            return when {
                a.semanticAction == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ || "read" in t -> "envelope-open"
                a.semanticAction == Notification.Action.SEMANTIC_ACTION_DELETE || "delete" in t -> "trash"
                a.semanticAction == Notification.Action.SEMANTIC_ACTION_ARCHIVE || "archive" in t -> "archive"
                a.semanticAction == Notification.Action.SEMANTIC_ACTION_MUTE || "mute" in t -> "bell-slash"
                a.semanticAction == Notification.Action.SEMANTIC_ACTION_CALL || "call" in t -> "phone"
                a.semanticAction == Notification.Action.SEMANTIC_ACTION_THUMBS_UP || "like" in t -> "check"
                "snooze" in t || "later" in t -> "alarm"; "share" in t -> "share-network"; "pause" in t -> "pause"; "resume" in t || "play" in t -> "play"
                "stop" in t || "cancel" in t || "dismiss" in t -> "x"; "copy" in t -> "copy"; "map" in t || "directions" in t -> "map-pin"
                else -> "arrow-square-out"
            }
        }

        fun say(c: Context, n: StatusBarNotification, text: String): Boolean {
            val (a, input) = answer(n.notification) ?: return false
            val intent = Intent(); val b = Bundle(); b.putCharSequence(input.resultKey, text)
            RemoteInput.addResultsToIntent(a.remoteInputs, intent, b); RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
            return fire(c, a.actionIntent, intent)
        }

        fun hints(n: StatusBarNotification): List<String> {
            val own = answer(n.notification)?.second?.choices?.map { it.toString() }.orEmpty()
            if (own.isNotEmpty()) return own
            val r = Ranking()
            return if (live?.currentRanking?.getRanking(n.key, r) == true) r.smartReplies.map { it.toString() } else emptyList()
        }
    }
}
