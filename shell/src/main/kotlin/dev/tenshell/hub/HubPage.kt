package dev.tenshell.hub

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateFormat
import android.view.KeyEvent
import dev.tenshell.home.HomeActivity
import dev.tenshell.kit.Act
import dev.tenshell.phone.Dial
import dev.tenshell.phone.Lines
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Entry
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Item
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.system.Go
import java.util.Calendar
import java.util.Date

/** The Hub: one list of all that came in, by day. */
class HubPage(context: Context) : ListPage(context) {
    private val items = HubItems(context) { list() }
    private var view = "hub"
    override val name get() = when (view) { "hub" -> "BlackBerry Hub"; "dear" -> "Priority Hub"; "notes" -> "Notifications"; "text" -> "Text Messages"; "call" -> "Calls"; else -> AppTalk.label(context, view) }
    override val entry get() = if (searching) null else view
    private var files = false
    private var quick = false
    private val gone = HashSet<String>()       // deleted, but it can still be taken back
    private val filters = LinkedHashSet<String>()

    val unread get() = items.all.any { it.unread }
    val stacks get() = items.stacks()
    var news: () -> Unit = {}
    val shade = HubShade(context)
    fun shade(on: Boolean) = shade.shade(on)
    fun dim(to: Float) = shade.dim(to)
    fun refresh() { items.soon(); restyle() }

    init {
        foot.set {
            start = Foot.Start.PANEL; onStart = { slide(if (panelOut) 0f else OPEN) }; dots = true; onDots = { pages.menu() }
            left = Act("Attachments", "paperclip") { files = !files; scroll.to(0f); list() }
            main = Act("Compose", "note-pencil") { compose() }
            right = Act("Search", "magnifying-glass") { search(true) }
        }
    }

    override val corner = Act("Instant Actions", "list-checks") { quick = !quick; list() }
    override val cornerOn get() = quick
    override val empty get() = if (searching) "No matches" else if (files || view != "hub") "No entries in this view" else "Nothing here yet"

    // ---- the list

    private val now get() = items.all.filter { it.key !in gone && seen(it) }
    private fun seen(i: HubItem) = when (view) { "hub" -> true; "dear" -> i.dear; "notes" -> i.kind == Kind.NOTICE; else -> i.whose == view } && (!files || i.files)

    private fun list() {
        val q = words.lowercase()
        val all = if (!searching) now else items.all.filter { it.key !in gone && (q.isEmpty() || it.title.lowercase().contains(q) || it.text.lowercase().contains(q) || it.numbers.any { n -> n.contains(q) }) && filters.all { f -> passes(f, it) } }
        val out = ArrayList<Row>(); var day = ""
        val format = DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMMyyyy"); val hour = DateFormat.getTimeFormat(context)
        val on = if (searching || files) emptyList() else if (view == "notes") items.going else if (view == "hub") items.going.filter { it.moves } else emptyList()
        val call = Lines.front != null && !searching && !files && view == "hub"
        if (on.isNotEmpty() || call) { out += Band("Ongoing"); if (call) out += OnCall(context); out += on }
        for (i in all) {
            val d = DateFormat.format(format, Date(i.time)).toString()
            if (d != day) { val at = i.time; out += Band(d) { bandActs(d, at) }; day = d }
            out += Item(i.key, i.icon, if (i.unread || i.failed) i.ink else GREY, i.title, i.text, hour.format(Date(i.time)), i.unread, colour = if (i.dear && view == "dear") HubItems.RED else i.colour,
                marks = listOfNotNull(if (i.files) "paperclip" else null, if (i.dear) "star" else null), count = if (i.unread) i.fresh else 0,
                cells = if (quick) listOf(Act(if (i.unread) "Mark Read" else "Unread", if (i.unread) "envelope-open" else "envelope-simple") { read(listOf(i), i.unread) }, Act("Delete", "trash") { delete(listOf(i)) })
                    else i.code?.takeIf { i.unread }?.let { code -> listOf(Act("Copy", "copy") { copy(code) }) }.orEmpty(),
                alert = i.failed, glyph = i.glyph, held = { acts(i) }) { open(i) }
        }
        show(out); news()
    }

    private fun passes(f: String, i: HubItem): Boolean {
        fun day(n: Int) = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); add(Calendar.DAY_OF_YEAR, -n) }.timeInMillis
        return when (f) { "Unread" -> i.unread; "Priority" -> i.dear; "With Attachment" -> i.files; "Today" -> i.time >= day(0); "Yesterday" -> i.time in day(1) until day(0); else -> i.time >= day(7) }
    }

    override fun searched(words: String) { if (!searching) filters.clear(); list() }

    override fun entries(): List<Entry> {
        if (searching) return listOf("Unread" to "envelope-simple", "Priority" to "star", "With Attachment" to "paperclip", "Today" to "calendar-blank", "Yesterday" to "calendar-blank", "Last 7 Days" to "calendar-blank").map { (n, i) ->
            Entry(n, i, n, ticked = n in filters) { if (!filters.remove(n)) { if (n in DAYS) filters.removeAll(DAYS); filters += n }; list() }
        }
        fun fresh(which: (HubItem) -> Boolean) = items.all.filter { which(it) && it.key !in gone }.sumOf { it.fresh }
        return buildList {
            add(Entry("hub", "tray-fill", "BlackBerry Hub", fresh = fresh { true }) { go("hub") })
            add(Entry("dear", "star-fill", "Priority Hub", fresh = fresh { it.dear }) { go("dear") })
            add(Entry("notes", "bell-fill", "Notifications", fresh = fresh { it.kind == Kind.NOTICE }) { go("notes") })
            add(Entry("text", "chat-circle-text-fill", "Text Messages", fresh = fresh { it.kind == Kind.TEXT }) { go("text") })
            for (app in items.all.filter { it.kept != null }.map { it.whose }.distinct().sortedBy { AppTalk.label(context, it).lowercase() }) {
                val i = items.all.first { it.whose == app }
                add(Entry(app, i.icon, AppTalk.label(context, app), fresh = fresh { it.whose == app }, glyph = i.glyph) { go(app) })
            }
            add(Entry("call", "phone-fill", "Calls", fresh = fresh { it.kind == Kind.CALL }) { go("call") })
        }
    }
    private fun go(to: String) { view = to; files = false; scroll.to(0f); selectNone(); list() }

    override fun back(): Boolean = super.back() || if (files) { files = false; list(); true } else if (view != "hub") { go("hub"); true } else false

    /** Shows a conversation at once, as when it was opened from outside. */
    fun talk(key: String, now: Boolean) {
        if (pages.deep) pages.drop(this)
        Desk.work.execute {
            val t: Talk? = if (key.startsWith("sms")) SmsTalk.of(context, key.drop(3).toLong()) else Store.of(context).talk(key)?.let { AppTalk(context, it) }
            post { if (t != null) pages.push(TalkPage(context, t), now) }
        }
    }

    // ---- what can be done

    private fun open(i: HubItem) {
        when (i.kind) {
            Kind.TEXT, Kind.TALK, Kind.MAIL -> pages.push(TalkPage(context, i.talk(context)!!))
            Kind.CALL -> { read(listOf(i), true); pages.push(CallPage(context, i.title, i.numbers.first())) }
            Kind.NOTICE -> { read(listOf(i), true); pages.push(NoticePage(context, i.note!!, i.title) { drop(listOf(i)) }) }
        }
    }

    private fun acts(i: HubItem): List<Act> = buildList {
        when (i.kind) {
            Kind.TEXT, Kind.TALK, Kind.MAIL -> add(Act("Reply", "arrow-bend-up-left", "R") { open(i) })
            Kind.NOTICE -> add(Act("Open", "arrow-square-out", "O") { NoticePage.open(context, i.note!!) })
            Kind.CALL -> {}
        }
        i.code?.let { add(Act("Copy $it", "copy") { copy(it) }) }
        val number = i.numbers.singleOrNull()?.takeIf { it.isNotEmpty() }
        if (number != null) {
            add(Act("Call", "phone", "L") { call(context, number) })
            if (i.kind == Kind.CALL) add(Act("Text", "chat-circle-text", "M") { pages.push(TalkPage(context, SmsTalk.to(context, listOf(number)))) })
        }
        if (i.kind == Kind.TALK || i.kind == Kind.MAIL) add(Act("Open in ${AppTalk.label(context, i.whose)}", "arrow-square-out", "O") { i.talk(context)!!.title() })
        (i.note ?: Notices.forTalk(i.key))?.let { addAll(Notices.acts(context, it).filter { a -> a.icon != "envelope-open" && a.icon != "trash" }) }
        add(if (i.unread) Act("Mark Read", "envelope-open", "K") { read(listOf(i), true) } else Act("Mark Unread", "envelope-simple", "K") { read(listOf(i), false) })
        if (i.kind != Kind.NOTICE) add(Act(if (i.dear) "Remove Priority" else "Add Priority", "star") { Store.of(context).dear(i.who, !i.dear); items.soon() })
        if (number != null) add(Act("Copy Number", "copy") { copy(number) })
        add(Act("Search by Sender", "magnifying-glass") { search(true, i.title) })
        add(Act("Select More", "list-checks") { selectMore(i.key) })
        add(Act("Delete", "trash", "Del", last = true) { delete(listOf(i)) })
    }

    override fun acts() = buildList {
        add(Act("Search", "magnifying-glass", "S") { search(true) }); add(Act("Compose", "note-pencil", "C") { compose() })
        if (now.any { it.unread }) add(Act("Mark All Read", "envelope-open") { read(now, true) })
        if (rows.isNotEmpty()) add(Act("Select More", "list-checks") { selectMore(null) })
        add(Act("Notification Settings", "bell") { start(Intent("android.settings.NOTIFICATION_SETTINGS")) })
        add(Act("Accounts", "user") { start(Intent(Settings.ACTION_SYNC_SETTINGS)) })
    }
    private fun start(i: Intent) = try { context.startActivity(i, Go.plain()) } catch (e: Exception) { pages.toast.say("Not available") }

    override fun picked(keys: Set<String>): List<Act> {
        fun l() = items.all.filter { it.key in keys }
        return listOf(Act("Mark Read", "envelope-open", on = keys.isNotEmpty()) { read(l(), true) }, Act("Mark Unread", "envelope-simple", on = keys.isNotEmpty()) { read(l(), false) }, Act("Delete", "trash", "Del", keys.isNotEmpty(), true) { delete(l()) })
    }

    private fun bandActs(day: String, at: Long) = listOf(
        Act("To Top", "arrow-up", "T") { scroll.glide(0f); invalidate() }, Act("To Bottom", "arrow-down", "B") { scroll.glide(scroll.end); invalidate() },
        Act("Next Day", "caret-down") { hop(day, 1) }, Act("Previous Day", "caret-up") { hop(day, -1) },
        Act("Mark Prior Read", "envelope-open") { val l = now.filter { it.time <= at && it.unread }; pages.dialog.ask("Mark Prior Read", "Mark all entries from $day and before as read?", Act("Cancel") {}, Act("Mark Read") { read(l, true) }) },
        Act("Delete Prior", "trash", last = true) { val l = now.filter { it.time <= at }; pages.dialog.ask("Delete Prior", "Delete all entries from $day and before?", Act("Cancel") {}, Act("Delete") { delete(l) }) },
    )
    private fun hop(day: String, by: Int) { val b = rows.filterIsInstance<Band>(); val n = b.indexOfFirst { it.name == day } + by; b.getOrNull(n)?.let { r -> rows.getOrNull(rows.indexOf(r) + 1)?.let { light(it.key) } } }

    private fun read(l: List<HubItem>, yes: Boolean) = Desk.work.execute { for (i in l) if (i.unread == yes) i.read(context, yes); items.soon() }
    private fun copy(text: String) { Notices.copy(context, text); pages.toast.say("Copied") }

    override fun erase(key: String) = delete(items.all.filter { it.key == key })

    /** They fold away at once, and are gone for good when they can no longer be brought back. */
    private fun delete(l: List<HubItem>) {
        if (l.isEmpty()) return
        val keys = l.map { it.key }
        for (k in keys) fold(k) { gone += k; list() }
        pages.toast.offer(if (l.size == 1) "Deleted" else "${l.size} Deleted", Act("Undo") { gone -= keys.toSet(); postDelayed({ gone -= keys.toSet(); list() }, 210) }) { drop(l) }
    }
    private fun drop(l: List<HubItem>) = Desk.work.execute { for (i in l) i.drop(context); items.soon(); postDelayed({ gone -= l.map { it.key }.toSet() }, 1500) }

    private fun compose() = pages.push(ComposePage(context))

    override fun letter(code: Int, e: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_U) {
            val from = rows.indexOfFirst { it.key == lit }
            val next = rows.withIndex().firstOrNull { (n, r) -> n > from && items.all.any { it.key == r.key && it.unread } } ?: return true
            light(next.value.key); return true
        }
        return super.letter(code, e)
    }

    // ---- to the left is home

    override fun aside(dx: Float): Boolean { HomeActivity.view?.pull(dx) ?: return false; return true }
    override fun asideEnd(vx: Float) { HomeActivity.view?.letGo(vx) }

    companion object {
        const val GREY = 0xFF8C8C8C.toInt()
        private val DAYS = setOf("Today", "Yesterday", "Last 7 Days")
        fun call(c: Context, number: String) = Dial.call(c, number)
    }
}
