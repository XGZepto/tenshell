package dev.tenshell.mail

import android.content.Context
import android.text.format.DateFormat
import dev.tenshell.hub.HubItems
import dev.tenshell.hub.HubPage
import dev.tenshell.hub.People
import dev.tenshell.kit.Act
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Item
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Pages
import dev.tenshell.kit.Row
import java.util.Date

/** The letters of one conversation, the newest first. */
class ThreadPage(context: Context, private val one: Letter) : ListPage(context), Erases {
    override val name = one.titled.replace(Regex("(?i)^((re|fw|fwd|aw|wg|sv):\\s*)+"), "").ifEmpty { "No Subject" }
    override val empty get() = "No messages"
    private var all = listOf<Letter>(); private val gone = HashSet<Long>(); private var mine = ""
    private val watch = { load() }
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; left = Act("Reply All", "arrow-bend-double-up-left") { newest()?.let { answer(pages, it, 2) } }; main = Act("Reply", "arrow-bend-up-left") { newest()?.let { answer(pages, it, 1) } }; right = Act("Search", "magnifying-glass") { search(true) }; dots = true; onDots = { pages.menu() } } }
    private fun newest() = all.firstOrNull { it.role != Role.DRAFTS && !it.out }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Post.changed += watch }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Post.changed -= watch }
    override fun came() { load() }
    private var first = true
    private fun load() { Desk.work.execute { val s = Letters.of(context); val l = s.thread(one.box, one.thread); mine = s.box(one.box)?.address.orEmpty(); post { all = l; list(); if (l.isEmpty() && !first && onTop) pages.pop(); first = false } } }
    override fun searched(words: String) = list()

    private fun list() {
        val q = words.lowercase(); val out = ArrayList<Row>(); var day = ""; val format = DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMMyyyy"); val hour = DateFormat.getTimeFormat(context)
        for (l in all) {
            val own = l.out || l.role == Role.SENT || l.role == Role.DRAFTS; val who = if (l.who.at.equals(mine, true)) "Me" else People.of(context, l.who.at)?.name ?: l.who.called
            if (l.id in gone || q.isNotEmpty() && !who.lowercase().contains(q) && !l.brief.lowercase().contains(q) && !l.subject.lowercase().contains(q)) continue
            val d = DateFormat.format(format, Date(l.time)).toString(); if (d != day) { out += Band(d); day = d }
            out += Item("mail${l.id}", if (l.trouble.isNotEmpty()) "warning-circle-fill" else if (l.role == Role.DRAFTS) "pencil-simple-fill" else if (l.out) "paper-plane-tilt-fill" else if (own) "paper-plane-right-fill" else if (l.seen) "envelope-open-fill" else "envelope-simple-fill", if (l.trouble.isNotEmpty()) HubItems.RED else if (l.seen) HubPage.GREY else HubItems.GOLD,
                who, (if (l.role == Role.DRAFTS) "Draft: " else "") + l.brief.ifEmpty { l.titled }, hour.format(Date(l.time)), !l.seen, marks = listOfNotNull(if (l.files > 0) "paperclip" else null, if (l.flag) "flag-fill" else null), alert = l.trouble.isNotEmpty(), held = { acts(l) }) { open(pages, l) { all } }
        }
        show(out)
    }
    private fun acts(l: Letter) = buildList {
        if (l.out || l.role == Role.DRAFTS) add(Act("Edit", "pencil-simple", "R") { open(pages, l) { all } })
        else { add(Act("Reply", "arrow-bend-up-left", "R") { answer(pages, l, 1) }); add(Act("Reply All", "arrow-bend-double-up-left", "L") { answer(pages, l, 2) }); add(Act("Forward", "arrow-bend-up-right", "F") { answer(pages, l, 3) }) }
        add(Act(if (l.seen) "Mark Unread" else "Mark Read", if (l.seen) "envelope-simple" else "envelope-open", "K") { Desk.work.execute { Post.seen(listOf(l), !l.seen) } })
        add(Act(if (l.flag) "Clear Flag" else "Flag", if (l.flag) "flag-off" else "flag", "W") { Desk.work.execute { Post.flag(listOf(l), !l.flag) } })
        if (l.uid > 0) add(Act("File", "folder", "I") { pages.push(ShelfPage(context, l.box, "File Message", l.folder) { f -> Desk.work.execute { Post.move(listOf(l), f) }; pages.toast.say("Filed") }) })
        add(Act("Select More", "list-checks") { selectMore("mail${l.id}") }); add(Act("Delete", "trash", "Del", last = true) { delete(listOf(l)) })
    }
    override fun acts() = listOf(Act("Search", "magnifying-glass", "S") { search(true) }, Act("Mark All Read", "envelope-open", on = all.any { !it.seen }) { Desk.work.execute { Post.seen(all, true) } }, Act("Select More", "list-checks", on = rows.isNotEmpty()) { selectMore(null) }, Act("Delete Conversation", "trash", last = true) { delete(all.filter { it.role != Role.SENT }.ifEmpty { all }) })
    override fun picked(keys: Set<String>): List<Act> {
        fun l() = all.filter { "mail${it.id}" in keys }
        return listOf(Act("Mark Read", "envelope-open", on = keys.isNotEmpty()) { val x = l(); Desk.work.execute { Post.seen(x, true) } }, Act("Mark Unread", "envelope-simple", on = keys.isNotEmpty()) { val x = l(); Desk.work.execute { Post.seen(x, false) } }, Act("Delete", "trash", "Del", keys.isNotEmpty(), true) { delete(l()) })
    }
    override fun erase(key: String) = delete(all.filter { "mail${it.id}" == key })
    private fun delete(l: List<Letter>) {
        if (l.isEmpty()) return
        for (x in l) fold("mail${x.id}") { gone += x.id; list() }
        pages.toast.offer(if (l.size == 1) "Deleted" else "${l.size} Deleted", Act("Undo") { gone -= l.map { it.id }.toSet(); postDelayed({ gone -= l.map { it.id }.toSet(); list() }, 210) }) { Desk.work.execute { Post.delete(l) } }
    }

    companion object {
        /** A letter to be read; one that is not sent yet is taken up again. */
        fun open(pages: Pages, l: Letter, now: Boolean = false, near: () -> List<Letter>) { if (l.role == Role.DRAFTS || l.out && l.trouble.isEmpty()) answer(pages, l, 0) else pages.push(LetterPage(pages.context, l, near), now) }
        fun answer(pages: Pages, l: Letter, how: Int) = Post.read(l) { b, no -> if (b == null) pages.toast.say(no ?: "Not here yet") else pages.push(WritePage(pages.context, l.box, l, b, how)) }
    }
}
