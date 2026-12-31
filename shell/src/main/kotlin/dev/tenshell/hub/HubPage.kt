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
import dev.tenshell.mail.AccountsPage
import dev.tenshell.mail.Box
import dev.tenshell.mail.Erases
import dev.tenshell.mail.Letter
import dev.tenshell.mail.Letters
import dev.tenshell.mail.Node
import dev.tenshell.mail.Post
import dev.tenshell.mail.Role
import dev.tenshell.mail.ShelfPage
import dev.tenshell.mail.Shelved
import dev.tenshell.mail.ThreadPage
import dev.tenshell.mail.Tree
import dev.tenshell.mail.WritePage
import dev.tenshell.system.Go
import java.util.Calendar
import java.util.Date

/** The Hub: one list of all that came in, by day. */
class HubPage(context: Context) : ListPage(context), Erases {
    private val items = HubItems(context) { if (shelf != null) load(); list() }
    private var view = "hub"
    override val name get() = when (view) { "hub" -> "BlackBerry Hub"; "dear" -> "Priority Hub"; "notes" -> "Notifications"; "text" -> "Text Messages"; "call" -> "Calls"; else -> shelf?.let(Tree::title) ?: box?.label ?: AppTalk.label(context, view) }
    override val entry get() = if (searching) null else view
    private val box get() = items.boxes.firstOrNull { "box${it.first.id}" == view }?.first
    /** A folder of a mailbox other than its inbox, and what lies in it. */
    private var shelf: Shelved? = null; private var inShelf = listOf<HubItem>()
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

    private val now get() = if (shelf != null) inShelf.filter { it.key !in gone && (!files || it.files) } else items.all.filter { it.key !in gone && seen(it) }
    private val every get() = if (shelf != null) (inShelf + items.all).distinctBy { it.key } else items.all
    private fun seen(i: HubItem) = when (view) { "hub" -> true; "dear" -> i.dear; "notes" -> i.kind == Kind.NOTICE; else -> i.whose == view } && (!files || i.files)

    private fun list() {
        val q = words.lowercase()
        // What was found by the words inside it.
        val inside = more.mapTo(HashSet()) { it.key }
        val all = if (!searching) now else (items.all + more.filter { m -> items.all.none { it.key == m.key } }).sortedByDescending { it.time }.filter { it.key !in gone && (q.isEmpty() || it.key in inside || it.title.lowercase().contains(q) || it.text.lowercase().contains(q) || it.numbers.any { n -> n.contains(q) } || it in more) && filters.all { f -> passes(f, it) } }
        val out = ArrayList<Row>(); var day = ""
        val format = DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMMyyyy"); val hour = DateFormat.getTimeFormat(context)
        val on = if (searching || files) emptyList() else if (view == "notes") items.going else if (view == "hub") items.going.filter { it.moves } else emptyList()
        val call = Lines.front != null && !searching && !files && view == "hub"
        if (on.isNotEmpty() || call) { out += Band("Ongoing"); if (call) out += OnCall(context); out += on }
        for (i in all) {
            val d = DateFormat.format(format, Date(i.time)).toString()
            if (d != day) { val at = i.time; out += Band(d) { bandActs(d, at) }; day = d }
            out += Item(i.key, i.icon, if (i.unread || i.failed) i.ink else GREY, i.title, i.text, hour.format(Date(i.time)), i.unread, colour = if (i.dear && view == "dear") HubItems.RED else i.colour,
                marks = listOfNotNull(if (i.files) "paperclip" else null, if (i.dear) "star" else null) + i.marks, count = if (i.unread) i.fresh else 0,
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

    override fun searched(words: String) { if (!searching) filters.clear(); more = emptyList(); list(); removeCallbacks(far); if (words.length > 1 && items.boxes.isNotEmpty()) postDelayed(far, 300) }
    /** Letters that are not in the Hub: from their folders here, then from the servers. */
    private var more = listOf<HubItem>()
    private val far = Runnable {
        val w = words; fun add(l: List<Letter>) = Desk.work.execute { val x = HubItems.letters(context, l); post { if (searching && words == w && x.isNotEmpty()) { more = (more + x).distinctBy { it.key }; list() } } }
        Desk.work.execute { add(Letters.of(context).find(w)); if (w.length > 2) for ((b, _) in items.boxes) Post.search(b.id, w) { l -> if (l != null) add(l) } }
    }

    override fun entries(): List<Entry> {
        if (searching) return listOf("Unread" to "envelope-simple", "Priority" to "star", "With Attachment" to "paperclip", "Today" to "calendar-blank", "Yesterday" to "calendar-blank", "Last 7 Days" to "calendar-blank").map { (n, i) ->
            Entry(n, i, n, ticked = n in filters) { if (!filters.remove(n)) { if (n in DAYS) filters.removeAll(DAYS); filters += n }; list() }
        }
        fun fresh(which: (HubItem) -> Boolean) = items.all.filter { which(it) && it.key !in gone }.sumOf { it.fresh }
        return buildList {
            add(Entry("hub", "tray-fill", "BlackBerry Hub", fresh = fresh { true }) { go("hub") })
            add(Entry("dear", "star-fill", "Priority Hub", fresh = fresh { it.dear }) { go("dear") })
            add(Entry("notes", "bell-fill", "Notifications", fresh = fresh { it.kind == Kind.NOTICE }) { go("notes") })
            for ((b, _) in items.boxes) add(Entry("box${b.id}", "envelope-simple-fill", b.label, fresh = fresh { it.whose == "box${b.id}" }) { go("box${b.id}") })
            add(Entry("text", "chat-circle-text-fill", "Text Messages", fresh = fresh { it.kind == Kind.TEXT }) { go("text") })
            for (app in items.all.filter { it.kept != null }.map { it.whose }.distinct().sortedBy { AppTalk.label(context, it).lowercase() }) {
                val i = items.all.first { it.whose == app }
                add(Entry(app, i.icon, AppTalk.label(context, app), fresh = fresh { it.whose == app }, glyph = i.glyph) { go(app) })
            }
            add(Entry("call", "phone-fill", "Calls", fresh = fresh { it.kind == Kind.CALL }) { go("call") })
        }
    }
    private fun go(to: String) { view = to; shelf = null; files = false; scroll.to(0f); selectNone(); list() }

    // ---- the folders under the title

    private val tree = Tree(context) { at = On.HEAD; headAt = 0; pages.requestFocus(); invalidate() }
    init { put(tree, 0, TOP.toInt(), W.toInt(), DROP.toInt()); tree.visibility = INVISIBLE; tree.end = { }; items.soon() }
    override val unfolds get() = !searching
    override val drop get() = DROP * unfoldAt
    override fun unfolding() { tree.visibility = if (unfoldAt > 0f) VISIBLE else INVISIBLE; tree.clipBounds = android.graphics.Rect(0, 0, W.toInt(), drop.toInt()); tree.translationX = panelX; foot.translationY = 130f * unfoldAt }
    override fun unfold() {
        if (unfolded) { unfolded = false; tree.leave(); pages.requestFocus(); pages.hideKeys(); return }
        slide(0f); selectNone(); scroll.grab(); tree.field.setText(""); tree.show(nodes()); unfolded = true; tree.field.requestFocus()
    }
    private fun nodes(): List<Node> {
        fun to(v: String, f: Shelved?): () -> Unit = { unfold(); go(v); if (f != null) { shelf = f; inShelf = emptyList(); load(); Post.look(f); list() } }
        fun folders(b: Box, l: List<Shelved>) = Tree.of(l, if (view != "box${b.id}") null else shelf?.id ?: l.firstOrNull { it.role == Role.INBOX }?.id) { f -> to("box${b.id}", f.takeIf { it.role != Role.INBOX }) }
        items.boxes.firstOrNull { "box${it.first.id}" == view }?.let { (b, l) -> return folders(b, l) }
        val e = entries(); return listOf(Node("hub", "tray-fill", "BlackBerry Hub", e.drop(1).map { x -> val b = items.boxes.firstOrNull { "box${it.first.id}" == x.key }; Node(x.key, x.icon, x.name, if (b != null) folders(b.first, b.second) else emptyList(), x.key == view, x.fresh, to(x.key, null)) }, view == "hub", go = to("hub", null)))
    }
    private fun load() { val f = shelf ?: return; Desk.work.execute { val l = HubItems.letters(context, Letters.of(context).at(f.id)); post { if (shelf === f) { inShelf = l; list() } } } }
    override fun tap(x: Float, y: Float) { if (unfolded && y > TOP) unfold() else super.tap(x, y) }
    override fun key(code: Int, e: KeyEvent): Boolean = if (unfolded && at != On.HEAD) tree.key(code, e) else if (unfolded && code == KeyEvent.KEYCODE_DPAD_DOWN) { at = On.NONE; tree.field.requestFocus(); invalidate(); true } else super.key(code, e)
    override fun restyle() { super.restyle(); tree.restyle() }

    override fun back(): Boolean = super.back() || if (files) { files = false; list(); true } else if (shelf != null) { go(view); true } else if (view != "hub") { go("hub"); true } else false

    /** Shows a conversation at once, as when it was opened from outside. */
    fun talk(key: String, now: Boolean) {
        if (pages.deep) pages.drop(this); if (unfolded) unfold()
        if (key == "mail") { Desk.work.execute { Letters.of(context).boxes().let { l -> post { go(l.singleOrNull()?.let { "box${it.id}" } ?: "hub") } } }; return }
        if (key.startsWith("letter")) { letter(key.drop(6).toLong(), now); return }
        Desk.work.execute {
            val t: Talk? = if (key.startsWith("sms")) SmsTalk.of(context, key.drop(3).toLong()) else Store.of(context).talk(key)?.let { AppTalk(context, it) }
            post { if (t is AppTalk && t.mail) t.letter() else if (t != null) pages.push(TalkPage(context, t), now) }
        }
    }

    private fun letter(id: Long, now: Boolean) = Desk.work.execute { val l = Letters.of(context).letter(id); post { if (l != null) letter(l, now) } }
    private fun letter(l: Letter, now: Boolean = false) = ThreadPage.open(pages, l, now) { this.now.filter { it.kind == Kind.LETTER && it.key.startsWith("mail${it.letters[0].id}") }.map { it.letters[0] } }

    // ---- what can be done

    private fun open(i: HubItem) {
        when (i.kind) {
            Kind.LETTER -> if (i.key.startsWith("mails")) pages.push(ThreadPage(context, i.letters[0])) else letter(i.letters[0])
            Kind.MAIL -> AppTalk(context, i.kept!!).letter()
            Kind.TEXT, Kind.TALK -> pages.push(TalkPage(context, i.talk(context)!!))
            Kind.CALL -> { read(listOf(i), true); pages.push(CallPage(context, i.title, i.numbers.first())) }
            Kind.NOTICE -> { read(listOf(i), true); pages.push(NoticePage(context, i.note!!, i.title) { drop(listOf(i)) }) }
        }
    }

    private fun acts(i: HubItem): List<Act> = buildList {
        when (i.kind) {
            Kind.TEXT, Kind.TALK, Kind.MAIL -> if (i.kind != Kind.MAIL || i.talk(context)!!.canSend) add(Act("Reply", "arrow-bend-up-left", "R") { pages.push(TalkPage(context, i.talk(context)!!)) })
            Kind.LETTER -> { val m = i.letters[0]; if (m.out || m.role == Role.DRAFTS) add(Act("Edit", "pencil-simple", "R") { letter(m) }) else { for ((n, a) in listOf(Act("Reply", "arrow-bend-up-left", "R") {}, Act("Reply All", "arrow-bend-double-up-left", "L") {}, Act("Forward", "arrow-bend-up-right", "F") {}).withIndex()) add(Act(a.name, a.icon, a.letter) { ThreadPage.answer(pages, m, n + 1) }) } }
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
        // One's own, not sent yet: nothing of what is done with one that came.
        val own = i.kind == Kind.LETTER && i.letters.size == 1 && i.letters[0].let { it.out || it.role == Role.DRAFTS }
        if (own && i.letters[0].trouble.isNotEmpty()) add(Act("Send Again", "resend") { Desk.work.execute { Post.again(i.letters[0]) } })
        if (!own) add(if (i.unread) Act("Mark Read", "envelope-open", "K") { read(listOf(i), true) } else Act("Mark Unread", "envelope-simple", "K") { read(listOf(i), false) })
        if (i.kind == Kind.LETTER && !own) {
            val on = i.letters.any { it.flag }; add(Act(if (on) "Clear Flag" else "Flag", if (on) "flag-off" else "flag", "W") { Desk.work.execute { Post.flag(if (on) i.letters else i.letters.take(1), !on) } })
            if (i.letters.all { it.uid > 0 }) add(Act("File", "folder", "I") { pages.push(ShelfPage(context, i.letters[0].box, "File Message", i.letters[0].folder) { f -> fold(i.key) { gone += i.key; list(); Desk.work.execute { Post.move(i.letters, f); postDelayed({ gone -= i.key }, 1500) } }; pages.toast.say("Filed") }) })
        }
        if (i.kind != Kind.NOTICE && !own) add(Act(if (i.dear) "Remove Priority" else "Add Priority", if (i.dear) "rank-down" else "rank-up") { Store.of(context).dear(i.who, !i.dear); items.soon() })
        if (number != null) add(Act("Copy Number", "copy") { copy(number) })
        if (!own) add(Act("Search by Sender", "by-sender") { search(true, i.title) })
        add(Act("Select More", "list-checks") { selectMore(i.key) })
        add(Act("Delete", "trash", "Del", last = true) { delete(listOf(i)) })
    }

    override fun acts() = buildList {
        add(Act("Search", "magnifying-glass", "S") { search(true) }); add(Act("Compose", "note-pencil", "C") { compose() })
        if (now.any { it.unread }) add(Act("Mark All Read", "envelope-open") { read(now, true) })
        if (rows.isNotEmpty()) add(Act("Select More", "list-checks") { selectMore(null) })
        add(Act("Notification Settings", "bell") { start(Intent("android.settings.NOTIFICATION_SETTINGS")) })
        if (items.boxes.isNotEmpty()) add(Act("Refresh", "refresh") { Post.refresh(box?.id); shelf?.let(Post::look) })
        add(Act("Email Accounts", "mail-accounts") { pages.push(AccountsPage(context)) })
        add(Act("Accounts", "user") { start(Intent(Settings.ACTION_SYNC_SETTINGS)) })
    }
    private fun start(i: Intent) = try { context.startActivity(i, Go.plain()) } catch (e: Exception) { pages.toast.say("Not available") }

    override fun picked(keys: Set<String>): List<Act> {
        fun l() = every.filter { it.key in keys }
        return listOf(Act("Mark Read", "envelope-open", on = keys.isNotEmpty()) { read(l(), true) }, Act("Mark Unread", "envelope-simple", on = keys.isNotEmpty()) { read(l(), false) }, Act("Delete", "trash", "Del", keys.isNotEmpty(), true) { delete(l()) })
    }

    private fun bandActs(day: String, at: Long) = listOf(
        Act("To Top", "arrow-up", "T") { scroll.glide(0f); invalidate() }, Act("To Bottom", "arrow-down", "B") { scroll.glide(scroll.end); invalidate() },
        Act("Next Day", "next") { hop(day, 1) }, Act("Previous Day", "previous") { hop(day, -1) },
        Act("Mark Prior Read", "prior-read") { val l = now.filter { it.time <= at && it.unread }; pages.dialog.ask("Mark Prior Read", "Mark all entries from $day and before as read?", Act("Cancel") {}, Act("Mark Read") { read(l, true) }) },
        Act("Delete Prior", "prior-delete", last = true) { val l = now.filter { it.time <= at }; pages.dialog.ask("Delete Prior", "Delete all entries from $day and before?", Act("Cancel") {}, Act("Delete") { delete(l) }) },
    )
    private fun hop(day: String, by: Int) { val b = rows.filterIsInstance<Band>(); val n = b.indexOfFirst { it.name == day } + by; b.getOrNull(n)?.let { r -> rows.getOrNull(rows.indexOf(r) + 1)?.let { light(it.key) } } }

    private fun read(l: List<HubItem>, yes: Boolean) = Desk.work.execute { for (i in l) if (i.unread == yes) i.read(context, yes); items.soon() }
    private fun copy(text: String) { Notices.copy(context, text); pages.toast.say("Copied") }

    override fun erase(key: String) = delete(every.filter { it.key == key })

    /** They fold away at once, and are gone for good when they can no longer be brought back. */
    private fun delete(l: List<HubItem>) {
        if (l.isEmpty()) return
        val keys = l.map { it.key }
        for (k in keys) fold(k) { gone += k; list() }
        pages.toast.offer(if (l.size == 1) "Deleted" else "${l.size} Deleted", Act("Undo") { gone -= keys.toSet(); postDelayed({ gone -= keys.toSet(); list() }, 210) }) { drop(l) }
    }
    private fun drop(l: List<HubItem>) = Desk.work.execute { for (i in l) i.drop(context); items.soon(); postDelayed({ gone -= l.map { it.key }.toSet() }, 1500) }

    private fun compose() = pages.push(box?.let { WritePage(context, it.id) } ?: ComposePage(context))

    override fun letter(code: Int, e: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_U) {
            val from = rows.indexOfFirst { it.key == lit }
            val next = rows.withIndex().firstOrNull { (n, r) -> n > from && every.any { it.key == r.key && it.unread } } ?: return true
            light(next.value.key); return true
        }
        return super.letter(code, e)
    }

    // ---- to the left is home

    override fun aside(dx: Float): Boolean { HomeActivity.view?.pull(dx) ?: return false; return true }
    override fun asideEnd(vx: Float) { HomeActivity.view?.letGo(vx) }

    companion object {
        private const val DROP = 464f
        const val GREY = 0xFF8C8C8C.toInt()
        private val DAYS = setOf("Today", "Yesterday", "Last 7 Days")
        fun call(c: Context, number: String) = Dial.call(c, number)
    }
}
