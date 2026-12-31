package dev.tenshell.people

import android.app.Activity
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Intents.Insert
import android.view.KeyEvent
import dev.tenshell.hub.People
import dev.tenshell.hub.SmsTalk
import dev.tenshell.hub.TalkPage
import dev.tenshell.kit.Act
import dev.tenshell.kit.AppActivity
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Entry
import dev.tenshell.kit.Field
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.Gap
import dev.tenshell.kit.Held
import dev.tenshell.kit.Line
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Part
import dev.tenshell.kit.Row
import dev.tenshell.kit.Stop
import dev.tenshell.kit.Title
import dev.tenshell.kit.Type
import dev.tenshell.kit.Words
import dev.tenshell.phone.Dial
import dev.tenshell.ui.Look
import kotlin.math.roundToInt

/** Contacts. */
class ContactsActivity : AppActivity() { override fun first() = AllPage(this) }

/** A contact another app asks for: to see, to change, to make, to choose. It goes when it is done. */
class CardActivity : AppActivity() {
    override fun first(): dev.tenshell.kit.Page {
        val i = intent; val d = i.data
        return when (i.action) {
            Intent.ACTION_PICK, Intent.ACTION_GET_CONTENT -> pick(i.resolveType(this).orEmpty() + (d?.path ?: ""))
            Intent.ACTION_INSERT -> EditPage(this, null, given(i)) { id -> setResult(RESULT_OK, Intent().setData(Book.uri(id)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }
            Intent.ACTION_INSERT_OR_EDIT -> add(given(i))
            ContactsContract.Intents.SHOW_OR_CREATE_CONTACT -> { val g = given(i); val it = Uri.decode(d?.schemeSpecificPart.orEmpty().substringBefore('?')); val mail = d?.scheme == "mailto"
                known(it, mail)?.let { id -> CardPage(this, id) } ?: add(if (it.isBlank()) g else if (mail) g.copy(mails = listOf(it to Email.TYPE_HOME) + g.mails) else g.copy(numbers = listOf(it to Phone.TYPE_MOBILE) + g.numbers)) }
            Intent.ACTION_EDIT -> EditPage(this, d?.let { Card.idOf(this, it) } ?: -1, given(i))
            else -> if (i.type in CARDS || d?.scheme in setOf("file") || d != null && contentResolver.getType(d) in CARDS) FilePage(this, d) else CardPage(this, d?.let { Card.idOf(this, it) } ?: -1)
        }
    }
    override fun onCreate(saved: android.os.Bundle?) { super.onCreate(saved); pages.out = { finish() } }

    private fun add(g: Given) = ChoosePage(this, "Add to Contact", { true }, new = { pages.push(EditPage(this, null, g) { finish() }) }, stays = true) { p -> pages.push(EditPage(this, p.id, g) { finish() }) }
    private fun known(it: String, mail: Boolean): Long? {
        if (it.isBlank()) return null
        val u = Uri.withAppendedPath(if (mail) Email.CONTENT_LOOKUP_URI else ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(it))
        return try { contentResolver.query(u, arrayOf(if (mail) Email.CONTACT_ID else ContactsContract.PhoneLookup._ID), null, null, null)?.use { c -> if (c.moveToFirst()) c.getLong(0) else null } } catch (e: SecurityException) { null }
    }

    private fun pick(what: String): ListPage {
        val number = "phone" in what; val mail = "email" in what
        fun give(u: Uri) { setResult(RESULT_OK, Intent().setData(u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); finish() }
        return ChoosePage(this, "Choose Contact", { p -> !number || p.numbers.isNotEmpty() }, stays = true) { p ->
            if (!number && !mail) { give(Book.uri(p.id)); return@ChoosePage }
            Desk.work.execute {
                val l = Card.read(this, p.id)?.of(if (mail) Email.CONTENT_ITEM_TYPE else Phone.CONTENT_ITEM_TYPE).orEmpty()
                runOnUiThread { fun one(f: Fact) = give(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, f.id))
                    if (l.size == 1) one(l[0]) else if (l.isNotEmpty()) pages.menu.open(Held(p.name, "", l.map { f -> Act("${f.kind}  ${People.nice(f.value)}", if (mail) "envelope-simple" else "phone") { one(f) } }), emptyList()) else pages.toast.say("No email address") }
            }
        }
    }
    private fun given(i: Intent): Given {
        val rows = i.getParcelableArrayListExtra(Insert.DATA, ContentValues::class.java).orEmpty()
        fun of(mime: String) = rows.filter { it.getAsString("mimetype") == mime }
        fun two(a: String, b: String, other: Int) = i.getStringExtra(a)?.takeIf { it.isNotBlank() }?.let { it to i.getIntExtra(b, other) }
        return Given(i.getStringExtra(Insert.NAME).orEmpty(), i.getStringExtra(Insert.COMPANY).orEmpty(), i.getStringExtra(Insert.JOB_TITLE).orEmpty(),
            listOfNotNull(two(Insert.PHONE, Insert.PHONE_TYPE, Phone.TYPE_MOBILE), two(Insert.SECONDARY_PHONE, Insert.SECONDARY_PHONE_TYPE, Phone.TYPE_WORK), two(Insert.TERTIARY_PHONE, Insert.TERTIARY_PHONE_TYPE, Phone.TYPE_HOME)) + of(Phone.CONTENT_ITEM_TYPE).mapNotNull { v -> v.getAsString("data1")?.let { it to (v.getAsInteger("data2") ?: Phone.TYPE_MOBILE) } },
            listOfNotNull(two(Insert.EMAIL, Insert.EMAIL_TYPE, Email.TYPE_HOME), two(Insert.SECONDARY_EMAIL, Insert.SECONDARY_EMAIL_TYPE, Email.TYPE_WORK)) + of(Email.CONTENT_ITEM_TYPE).mapNotNull { v -> v.getAsString("data1")?.let { it to (v.getAsInteger("data2") ?: Email.TYPE_HOME) } },
            i.getStringExtra(Insert.POSTAL).orEmpty(), i.getStringExtra(Insert.NOTES).orEmpty())
    }
    private companion object { val CARDS = setOf("text/x-vcard", "text/vcard", "text/directory") }
}

/** Everyone, the favourites over them; the side panel turns it to the favourites alone, or the groups. */
class AllPage(context: Context) : PeopleList(context) {
    private var side = "all"
    private var crowds = listOf<Crowd>()
    override val name get() = when (side) { "dear" -> "Favorites"; "groups" -> "Groups"; else -> "All" }
    override val empty get() = if (!book.read) "" else when (side) { "dear" -> "No Favorites"; "groups" -> "No Groups"; else -> "No Contacts" }
    override val hint = "Search contacts"
    override val entry get() = side
    override fun entries() = listOf(Entry("all", "address-book", "All", "All Contacts") { go("all") }, Entry("dear", "star-fill", "Favorites", "Favorite Contacts") { go("dear") }, Entry("groups", "users-fill", "Groups", "Contact Groups") { go("groups") })
    private fun go(s: String) { if (s == side) return; search(false); side = s; scroll.to(0f); light(null); turnt() }

    init { foot.set { start = Foot.Start.PANEL; onStart = { slide(if (panelOut) 0f else OPEN) }; left = Act("New Contact", "contact-new") { Cards.create(pages) }; main = Act("Search", "magnifying-glass") { search(true) }; right = Act("New Group", "users-three") { pages.push(GroupEdit(context, null, emptyList())) } } }
    override fun came() = turnt()
    override fun seen() = turnt()
    private fun turnt() { if (side == "groups") Desk.work.execute { val l = Crowds.all(context); post { crowds = l; list() } } else list() }

    override fun who(p: Person) = side != "dear" || p.dear || searching
    override fun list() = if (side == "groups" && !searching) show(crowds.map { GroupRow(it) }) else super.list()
    override fun head(): List<Row> {
        val l = if (side == "all") book.all.filter { it.dear } else emptyList()
        return if (l.isEmpty()) emptyList() else listOf(Band("FAVORITES")) + l.chunked(4).mapIndexed { n, r -> DearRow("dear$n", r, book, r.map { p -> Act(p.name, held = { Held(p.name, p.company, acts(p)) }) { open(p) } }) }
    }
    override fun rowsOf(p: Person, hit: IntRange?): List<Row> = listOf(PersonRow(book, p, hit = hit, held = { acts(p) }) { open(p) })
    private fun open(p: Person) = pages.push(CardPage(context, p.id))

    private fun number(p: Person, go: (String) -> Unit) { val l = p.numbers.filter { it.speaks }; if (l.size == 1) go(l[0].number) else pages.menu.open(Held(p.name, "", l.map { n -> Act("${n.kind}  ${People.nice(n.number)}", "phone") { go(n.number) } }), emptyList()) }
    private fun acts(p: Person): List<Act> { val n = p.numbers.any { it.speaks }; return listOf(Act("Call", "phone", on = n) { number(p) { Dial.call(context, it) } }, Act("Send Text Message", "chat-circle-text", on = n) { number(p) { x -> Desk.work.execute { val t = SmsTalk.to(context, listOf(x)); post { pages.push(TalkPage(context, t)) } } } },
        Act("Edit", "pencil-simple") { pages.push(EditPage(context, p.id)) }, Act(if (p.dear) "Remove Favorite" else "Add to Favorites", if (p.dear) "favourite-remove" else "favourite-add") { book.dear(p, !p.dear) }, Act("Share Contact", "contact-share") { Cards.share(context, listOf(p.id)) },
        Act("Select More", "list-checks") { selectMore("p${p.id}") }, Act("Delete", "trash", "Del", last = true) { away(listOf(p)) }) }
    override fun acts() = listOf(Act("New Contact", "contact-new") { Cards.create(pages) }, Act("Search", "magnifying-glass") { search(true) }, Act("New Group", "users-three") { pages.push(GroupEdit(context, null, emptyList())) }, Act("Select More", "list-checks", on = side != "groups" && rows.any { it.ticks }) { selectMore(null) })
    override fun picked(keys: Set<String>): List<Act> {
        fun l() = book.all.filter { "p${it.id}" in keys }
        return listOf(Act("Share", "share-network", on = keys.isNotEmpty()) { Cards.share(context, l().map { it.id }) }, Act("Link", "link", on = keys.size > 1) { val all = l().map { it.id }; Desk.work.execute { val r = all.map { Card.raws(context, it) }; for (a in r.indices) for (b in a + 1 until r.size) Card.join(context, r[a], r[b], true) } }, Act("Delete", "trash", "Del", keys.isNotEmpty(), last = true) { away(l()) })
    }
    override fun key(code: Int, e: KeyEvent): Boolean { if (code == KeyEvent.KEYCODE_CALL) { if (e.repeatCount == 0) (litRow as? PersonRow)?.who?.let { p -> if (p.numbers.any { it.speaks }) number(p) { Dial.call(context, it) } }; return true }; return super.key(code, e) }
    override fun back(): Boolean { if (super.back()) return true; if (side != "all") { go("all"); return true }; return false }

    private inner class GroupRow(private val g: Crowd) : Row("group${g.ids[0]}", (94f * Type.k).roundToInt().toFloat()) {
        override val name = g.name
        override val about = if (g.members.size == 1) "1 contact" else "${g.members.size} contacts"
        override fun open() = pages.push(GroupPage(context, g))
        override fun acts() = listOf(Act("Edit", "pencil-simple") { pages.push(GroupEdit(context, g, emptyList())) }, Act("Delete", "trash", "Del", last = true) { pages.dialog.ask("Delete", "Delete the group ${g.name}? Its contacts stay.", Act("Cancel") {}, Act("Delete") { fold(key) {}; Desk.work.execute { Crowds.drop(context, g); post { turnt() } } }) })
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) { faces(c, l, book, g.members, 0f, y, tall - 4f); Type.name.typeface = Look.regular; Type.name.color = if (lit) Color.WHITE else l.colors.text; val s = Look.short(name, Type.name, 590f); c.drawText(s, 0, s.length, tall + 6f, y + tall / 2 + 10f * Type.k, Type.name) }
    }
    companion object {
        /** Up to three of a group in one square: a tall one at the left, two at the right. */
        fun faces(c: Canvas, l: ListPage, book: Book, ids: List<Long>, x: Float, y: Float, size: Float) {
            val bright = l.colors.bright; val p = ids.mapNotNull(book::person).take(3); val h = size / 2
            fun one(who: Person?, x: Float, y: Float, w: Float, t: Float) { val f = book.face(who) { l.invalidate() }; if (f != null) Type.face(c, f, x, y, w, t) else Type.figure(c, x, y, w, bright, t) }
            when { p.size < 2 -> one(p.firstOrNull(), x, y, size, size); p.size == 2 -> { one(p[0], x, y, h - 1, size); one(p[1], x + h + 1, y, h - 1, size) }; else -> { one(p[0], x, y, h - 1, size); one(p[1], x + h + 1, y, h - 1, h - 1); one(p[2], x + h + 1, y + h + 1, h - 1, h - 1) } }
        }
    }
}

/** The favourites: four squares of 176 to a row, 4 between, the name on its shade. */
private class DearRow(key: String, private val who: List<Person>, private val book: Book, override val cells: List<Act>) : Row(key, 180f) {
    override val own get() = true
    override val whole get() = false
    override val start get() = 0
    override fun cellAt(x: Float) = cells.getOrNull((x / 180f).toInt())
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val bright = l.colors.bright; val p = l.paint
        for ((n, w) in who.withIndex()) {
            val x = n * 180f + 2f; val a = cells[n]; val on = l.lights(a) || l.pressedCell === a; val t = y + 2f
            val f = book.face(w) { l.invalidate() }
            if (f != null) Type.face(c, f, x, t, 176f) else Type.figure(c, x, t, 176f, bright, ground = if (on) Look.FOCUS else if (bright) 0xFFD5D5D5.toInt() else 0xFF141414.toInt())
            if (on && f != null) { p.color = 0x80087099.toInt(); c.drawRect(x, t, x + 176f, t + 176f, p) }
            shade.shader = LinearGradient(0f, t + 84f, 0f, t + 176f, 0, 0xB0000000.toInt(), Shader.TileMode.CLAMP); c.drawRect(x, t + 84f, x + 176f, t + 176f, shade)
            c.save(); c.clipRect(x, t, x + 176f, t + 176f); val s = Look.short(w.name, ink, 168f); c.drawText(s, 0, s.length, x + 5f, t + 167f, ink); c.restore()
        }
    }
    private companion object { val ink = Look.text(27f, Look.regular, Color.WHITE); val shade = Paint() }
}

/** A group: who is in it. */
class GroupPage(context: Context, private var g: Crowd) : PeopleList(context) {
    override val name get() = g.name
    override val searches get() = false
    override val empty get() = "No Members"
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; main = Act("Edit", "pencil-simple") { edit() }; right = Act("Text All", "chat-circle-text") { text() }; dots = true; onDots = { pages.menu() } } }
    override fun came() = load()
    private fun load(): Unit = Desk.work.execute { val n = Crowds.all(context).firstOrNull { it.ids.any { i -> i in g.ids } }; post { if (n == null) pages.back() else { g = n; list() } } }
    override fun list(): Unit = show(book.all.filter { it.id in g.members }.map { p -> PersonRow(book, p, ticks = false, held = { listOf(Act("Remove from Group", "trash", "Del", last = true) { fold("p${p.id}") {}; Desk.work.execute { Crowds.keep(context, g, g.name, g.members - p.id); post { load() } } }) }) { pages.push(CardPage(context, p.id)) } })
    override fun rowsOf(p: Person, hit: IntRange?) = emptyList<Row>()
    private fun edit() = pages.push(GroupEdit(context, g, emptyList()))
    private fun text() { val l = book.all.filter { it.id in g.members }.mapNotNull { p -> (p.numbers.firstOrNull { it.type == Phone.TYPE_MOBILE } ?: p.numbers.firstOrNull { it.speaks })?.number }; if (l.isNotEmpty()) Desk.work.execute { val t = SmsTalk.to(context, l); post { pages.push(TalkPage(context, t)) } } }
    override fun letter(code: Int, e: KeyEvent) = false
    override fun acts() = listOf(Act("Edit", "pencil-simple") { edit() }, Act("Text All", "chat-circle-text", on = g.members.isNotEmpty()) { text() }, Act("Share Contacts", "contact-share", on = g.members.isNotEmpty()) { Cards.share(context, g.members) },
        Act("Delete", "trash", "Del", last = true) { pages.dialog.ask("Delete", "Delete the group ${g.name}? Its contacts stay.", Act("Cancel") {}, Act("Delete") { val x = g; pages.pop(); Desk.work.execute { Crowds.drop(context, x); post { pages.top.seen() } } }) })
}

/** A group being made or changed. */
class GroupEdit(context: Context, private val g: Crowd?, start: List<Long>) : FormPage(context) {
    override val name get() = if (g == null) "Create Group" else "Edit Group"
    private val book = Book.of(context)
    private val word = Field(context, if (g == null) "New Contact Group" else "Contact Group", 30f) { invalidate() }.apply { fill(g?.name.orEmpty()) }
    private val had = (g?.members ?: emptyList()) + start; private val members = ArrayList(had)
    override val ready get() = word.text.isNotBlank()
    override val changed get() = word.text.toString() != g?.name.orEmpty() || members != had
    init { foot.set { middle = Act("Add Contacts", "contact-add") { add() }; dots = true; onDots = { pages.menu() } } }
    private var up = false
    override fun came() { lay(); if (!up) { up = true; stand(word) } }
    private fun lay() {
        parts.clear(); parts += Gap(18f); parts += Words("Group Name", soft = true); parts += Line(word); parts += Gap(30f); parts += Title("Group Members")
        for (id in members) book.person(id)?.let { parts += Member(it) }
        if (members.isEmpty()) parts += None()
        arrange()
    }
    private fun add() = pages.push(ManyPage(context, members.toSet()) { members += it; lay() })
    override fun acts() = listOf(Act("Add Contacts", "contact-add") { add() }, Act("Save", "save", on = ready) { save() }, Act("Cancel", "cancel") { cancel() })
    override fun save() { val n = word.text.toString().trim(); val l = members.toList(); Desk.work.execute { try { Crowds.keep(context, g, n, l) } catch (e: Exception) { android.util.Log.w("tenshell", "group", e) }; post { pages.pop() } } }
    private inner class None : Part() { override val tall = 300f; override fun draw(c: Canvas, y: Float) { soft.color = colors.second; c.drawText("No Members", 360f, y + 180f, soft) } }
    private val soft = Look.text(34f, Look.lightItalic, 0, Paint.Align.CENTER)
    private inner class Member(private val p: Person) : Part() {
        override val tall = 94f
        override val stops = listOf(Stop(640f, 720f, 0f, 92f, key = p.id) { members -= p.id; lay() })
        override fun draw(c: Canvas, y: Float) {
            val f = book.face(p) { this@GroupEdit.invalidate() }; if (f != null) Type.face(c, f, 0f, y, 90f) else Type.figure(c, 0f, y, 90f, colors.bright)
            Type.name.typeface = Look.regular; Type.name.color = colors.text; val s = Look.short(p.name, Type.name, 520f); c.drawText(s, 0, s.length, 100f, y + 57f, Type.name)
            Line.cross(c, this@GroupEdit, p.id, y + 46f); paint.color = colors.rule; c.drawRect(0f, y + 92f, 720f, y + 94f, paint)
        }
    }
}

/** Several to pick, ticked as one goes. */
class ManyPage(context: Context, private val not: Set<Long>, private val got: (List<Long>) -> Unit) : PeopleList(context) {
    override val name = "Add Contacts"
    private var up = false
    override fun came() { super.came(); if (!up) { up = true; selectMore(null) } }
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() } } }
    override fun who(p: Person) = p.id !in not
    override fun rowsOf(p: Person, hit: IntRange?) = listOf(PersonRow(book, p, hit = hit, held = { emptyList() }) {})
    override fun picked(keys: Set<String>) = listOf(Act("Add", "check", on = keys.isNotEmpty()) { val l = book.all.filter { "p${it.id}" in keys }.map { it.id }; pages.pop(); got(l) })
    override fun back(): Boolean { selectNone(); return false }
}

/** Contacts in a file: how many there are, and into the phone with them. */
class FilePage(context: Context, private val file: Uri?) : ListPage(context) {
    override val name = "Import Contacts"
    override val searches get() = false
    override val empty get() = if (read) "No contacts in this file" else ""
    private var read = false; private var all = listOf<Given>()
    private fun buttons() = foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; main = Act("Import", "download-simple", on = all.isNotEmpty()) { keep() } }
    init { buttons() }
    override fun came() { if (!read) Desk.work.execute { val l = try { file?.let { context.contentResolver.openInputStream(it) }?.use { Vcard.read(it.readBytes()) } } catch (e: Exception) { android.util.Log.w("tenshell", "file", e); null }.orEmpty(); post { read = true; all = l; buttons(); show(l.mapIndexed { n, g -> OneRow(g.name.ifEmpty { g.company.ifEmpty { g.numbers.firstOrNull()?.first ?: "${n + 1}" } }) { pages.push(EditPage(context, null, g)) } }) } } }
    private fun keep() { val l = all; Desk.work.execute { val n = l.count { try { Vcard.keep(context, it); true } catch (e: Exception) { false } }; post { pages.toast.say(if (n == 1) "1 contact imported" else "$n contacts imported"); all = emptyList(); buttons(); postDelayed({ pages.out() }, 1200) } } }
}
