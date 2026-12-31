package dev.tenshell.people

import android.content.Context
import android.graphics.Canvas
import android.view.KeyEvent
import dev.tenshell.hub.Notices
import dev.tenshell.hub.People
import dev.tenshell.kit.Act
import dev.tenshell.kit.Band
import dev.tenshell.kit.Foot
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.phone.Dial
import dev.tenshell.phone.PhonePage
import dev.tenshell.ui.Look

/** Contacts in alphabetical sections. Typing letters searches them. */
abstract class PeopleList(context: Context) : ListPage(context) {
    protected val book = Book.of(context)
    override val empty get() = if (book.read) "No contacts" else ""
    private val again: () -> Unit = { list() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); book.changed += again }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); book.changed -= again }
    override fun came() = list()
    override fun searched(words: String) { changedWords(); list() }
    protected open fun changedWords() {}

    /** Filters which contacts are listed. */
    protected open fun who(p: Person) = true
    /** Rows before the first contact. */
    protected open fun head(): List<Row> = emptyList()
    protected abstract fun rowsOf(p: Person, hit: IntRange?): List<Row>

    protected open fun list() {
        val out = ArrayList<Row>(); val q = words
        if (q.isEmpty()) {
            out += head(); var letter = ""
            for (p in book.all) { if (!who(p)) continue; if (p.letter != letter) { letter = p.letter; out += Band(letter) }; out += rowsOf(p, null) }
        } else for (p in book.all) {
            if (!who(p)) continue
            val hit = Match.letters(p.name, q)
            if (hit != null || p.company.contains(q, true) || Match.digits(q).let { d -> d.isNotEmpty() && p.numbers.any { n -> Match.digits(n.number).contains(d) } }) out += rowsOf(p, hit)
        }
        show(out)
    }

    /** Typing a letter or digit starts the search. */
    override fun letter(code: Int, e: KeyEvent): Boolean {
        val ch = e.unicodeChar.toChar()
        if (choosing || code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_SPACE || !ch.isLetterOrDigit()) return super.letter(code, e)
        search(true, ch.toString()); return true
    }

    protected fun copy(n: String) { Notices.copy(context, n); pages.toast.say("Copied") }
    protected fun away(l: List<Person>) = pages.dialog.ask("Delete", if (l.size == 1) "Delete ${l[0].name}?" else "Delete ${l.size} contacts?", Act("Cancel") {}, Act("Delete") { for (p in l) fold("p${p.id}") {}; book.delete(l.map { it.id }) })
}

/** Picks one contact. */
class ChoosePage(context: Context, override val name: String = "Choose Contact", private val fit: (Person) -> Boolean = { p -> p.numbers.any { it.speaks } }, private val new: (() -> Unit)? = null, private val stays: Boolean = false, private val got: (Person) -> Unit) : PeopleList(context) {
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; main = Act("Search", "magnifying-glass") { search(true) } } }
    override fun who(p: Person) = fit(p)
    override fun head() = if (new == null) emptyList() else listOf(NewRow(new))
    override fun rowsOf(p: Person, hit: IntRange?) = listOf(PersonRow(book, p, ticks = false, hit = hit, held = { emptyList() }) { if (!stays) pages.pop(); got(p) })
}

/** The Phone app's contacts tab. A tap expands the row. */
class PeoplePane(context: Context) : PeopleList(context) {
    private val phone get() = host as PhonePage
    private val speed: (String) -> Unit = { phone.put(it) }
    override val name = "Contacts"
    override val top get() = 127f
    override val place = intArrayOf(31, 56, 640, 56)
    override val footStays get() = true
    override val hint = "Search contacts"
    private var opened = -1L
    private val slant = Look.text(32f, Look.italic, 0)

    override fun changedWords() { opened = -1 }
    override fun restyle() { super.restyle(); invalidate() }

    override fun bar(c: Canvas) {
        val bright = colors.bright
        fill.color = if (bright) 0xFFE6E6E6.toInt() else 0xFF282828.toInt(); c.drawRect(0f, 0f, W, 122f, fill)
        fill.color = colors.surface; c.drawRect(0f, 0f, W, BAR, fill)
        fill.color = if (bright) -1 else 0xFF202020.toInt(); c.drawRect(16f, 56f, 704f, 112f, fill)
        if (at == On.HEAD) { fill.color = Look.ACCENT; for (r in listOf(floatArrayOf(16f, 56f, 704f, 59f), floatArrayOf(16f, 109f, 704f, 112f), floatArrayOf(16f, 56f, 19f, 112f), floatArrayOf(701f, 56f, 704f, 112f))) c.drawRect(r[0], r[1], r[2], r[3], fill) }
        Look.line(c, 122f, 127f)
        if (!searching) { slant.color = if (bright) 0xFF8C8C8C.toInt() else 0xFF6F6F6F.toInt(); c.drawText(hint, 31f, 95f, slant) }
        else if (words.isNotEmpty()) Look.icon(c, "x", 680f, 84f, 32f, colors.second)
    }
    override fun tap(x: Float, y: Float) { if (y in BAR..top) { if (!searching) search(true) else if (x > 650f && words.isNotEmpty()) field?.setText("") } else super.tap(x, y) }
    override fun toHead() { if (searching) super.toHead() else { search(true) } }

    override fun rowsOf(p: Person, hit: IntRange?): List<Row> {
        val on = p.id == opened; val out = ArrayList<Row>()
        out += PersonRow(book, p, on, hit = hit, held = { acts(p) }) { open(if (on) -1 else p.id) }
        if (on) {
            out += UnderRow("p${p.id}v", "user", "View Contact Details", "") { Cards.view(pages, p.id) }
            for ((n, x) in p.numbers.withIndex()) if (x.speaks) out += UnderRow("p${p.id}n$n", "phone", People.nice(x.number), x.kind, held = { listOf(Act("Call", "phone") { Dial.call(context, x.number) }, Act("Send Text Message", "chat-circle-text") { Dial.text(context, x.number) }, Act("Copy Number", "copy") { copy(x.number) }, Act("Add to Speed Dial", "favourite-add") { speed(x.number) }) }) { Dial.call(context, x.number) }
        }
        return out
    }
    private fun open(id: Long) {
        val keys = at == On.LIST; opened = id; list()
        if (id >= 0) { val p = book.person(id) ?: return; if (keys) light("p${id}v"); postOnAnimation { reveal(p.numbers.indexOfLast { it.speaks }.let { if (it < 0) "p${id}v" else "p${id}n$it" }) } }
    }
    override fun back(): Boolean { if (super.back()) return true; if (opened >= 0) { val was = opened; opened = -1; list(); if (at == On.LIST) light("p$was"); return true }; return false }

    private fun acts(p: Person) = buildList<Act> {
        val n = p.numbers.filter { it.speaks }
        if (n.size < 2) add(Act("Call", "phone", on = n.isNotEmpty()) { Dial.call(context, n[0].number) }) else n.forEach { x -> add(Act("Call ${x.kind}", "phone") { Dial.call(context, x.number) }) }
        add(Act("Send Text Message", "chat-circle-text", on = n.isNotEmpty()) { phone.number(p) { Dial.text(context, it) } })
        add(Act("Add to Speed Dial", "favourite-add", on = n.isNotEmpty()) { phone.number(p, speed) })
        add(Act("View Contact Details", "address-book") { Cards.view(pages, p.id) })
        add(Act("Select More", "list-checks") { opened = -1; list(); selectMore("p${p.id}") })
        add(Act("Delete", "trash", "Del", last = true) { away(listOf(p)) })
    }
    override fun acts() = listOf(Act("New Contact", "contact-new") { Cards.create(pages) }, Act("Search", "magnifying-glass") { search(true) }, Act("Select More", "list-checks", on = book.all.isNotEmpty()) { opened = -1; list(); selectMore(null) })
    override fun picked(keys: Set<String>) = listOf(Act("Delete", "trash", "Del", keys.isNotEmpty()) { away(book.all.filter { "p${it.id}" in keys }) })
}
