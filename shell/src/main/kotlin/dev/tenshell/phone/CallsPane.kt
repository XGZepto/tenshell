package dev.tenshell.phone

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.provider.CallLog
import android.text.format.DateFormat
import android.view.KeyEvent
import dev.tenshell.hub.CallPage
import dev.tenshell.hub.Notices
import dev.tenshell.hub.People
import dev.tenshell.kit.Act
import dev.tenshell.kit.Band
import dev.tenshell.kit.Held
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.people.Book
import dev.tenshell.people.Cards
import dev.tenshell.people.ChoosePage
import dev.tenshell.ui.Look
import java.time.format.DateTimeFormatter
import java.util.Date
import kotlin.math.roundToInt

/** The call list, newest first, below four speed dial tiles and the All/Missed switch. */
class CallsPane(context: Context) : ListPage(context) {
    private val phone get() = host as PhonePage
    override val name = "Calls"
    override val searches get() = false
    override val top get() = BAR
    private val book = Book.of(context)
    private val speed = Speed(context)
    private var all = listOf<Call>()
    private var missed = false
    private var opened: String? = null
    private val calls = Calls(context) { all = it; phone.missed(it.count { c -> c.missed && c.fresh }); list(); if (onTop && phone.front) look() }
    private val again: () -> Unit = { list() }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); calls.open(); book.changed += again }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); calls.close(); book.changed -= again }
    override fun came() { list(); look() }
    override fun seen() = look()
    /** Missed calls are marked as seen once the list is viewed. */
    fun look() { if (all.any { it.fresh && it.missed }) Calls.seen(context) }

    override fun bar(c: Canvas) { fill.color = colors.surface; c.drawRect(0f, 0f, W, BAR, fill) }

    private fun list() {
        val out = ArrayList<Row>(); val hour = DateFormat.getTimeFormat(context)
        val tiles = speed.all + List((4 - speed.all.size % 4) % 4 + if (speed.all.isEmpty()) 4 else 0) { "" }
        tiles.chunked(4).forEachIndexed { n, l -> out += Tiles("tiles$n", l.map(::tile), book) }
        out += Halves(missed) { m -> if (missed != m) { missed = m; opened = null; list() } }
        val runs = Calls.runs(if (missed) all.filter { it.missed } else all)
        if (runs.isEmpty()) out += None(missed)
        var day: java.time.LocalDate? = null; val now = java.time.LocalDate.now()
        for (r in runs) {
            if (r.last.day != day) { day = r.last.day; out += Band(day.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(resources.configuration.locales[0], if (day.year == now.year) "EEEEdMMMM" else "EEEEdMMMMyyyy")))) }
            out += CallRow(r, hour.format(Date(r.last.at)), r.key == opened)
            if (r.key == opened) out += Strip(r)
        }
        show(out)
    }

    // ---- Speed dial tiles

    private fun tile(n: String): Tile = when (n) {
        "" -> Tile("Add Number", "", null, Act("Add Number") { pages.push(ChoosePage(context) { p -> phone.number(p) { put(it) } }) })
        Speed.VOICEMAIL -> Tile("Voicemail", "", null, Act("Voicemail", held = { Held("Voicemail", "", listOf(Act("Remove", "trash", "Del", last = true) { speed.mail(false); list() })) }) { Dial.voicemail(context) }, true)
        else -> {
            val p = book.of(n); val shown = People.nice(n); val kind = p?.numbers?.firstOrNull { Book.same(it.number, n) }?.kind
            Tile(p?.name ?: shown, if (p == null) "" else listOfNotNull(shown, kind).joinToString(", "), p, Act(p?.name ?: shown, held = { Held(p?.name ?: shown, if (p == null) "" else shown, buildList {
                add(Act("Copy Number", "copy") { copy(n) })
                add(if (p == null) Act("Add to Contact", "contact-add") { Cards.add(pages, n) } else Act("View Contact", "contact-open") { Cards.view(pages, p.id) })
                p?.numbers?.filter { it.speaks && !Book.same(it.number, n) }?.forEach { o -> add(Act("Call ${o.kind}", "phone") { Dial.call(context, o.number) }) }
                add(Act("Send Text Message", "chat-circle-text", "M") { Dial.text(context, n) })
                if (Speed.VOICEMAIL !in speed.all) add(Act("Add Voicemail", "voicemail-add") { speed.mail(true); list() })
                add(Act("Remove", "trash", "Del", last = true) { speed.remove(n); list() })
            }) }) { Dial.call(context, n) })
        }
    }
    fun put(number: String) { if (speed.add(number)) { pages.toast.say("Added to Speed Dial"); list() } else pages.toast.say("Already in Speed Dial") }
    private fun copy(n: String) { Notices.copy(context, n); pages.toast.say("Copied") }

    /** The number of the nth tile, for holding a dial pad key. */
    fun tileAt(n: Int): String? = speed.all.getOrNull(n - 1)

    // ---- Calls

    private fun view(r: Run) = pages.push(CallPage(context, who(r), r.last.number, r.calls.map { it.id }))
    private fun who(r: Run) = book.of(r.last.number)?.name ?: r.last.name.ifEmpty { if (r.last.number.isEmpty()) "Unidentified Caller" else People.nice(r.last.number) }

    private inner class CallRow(val r: Run, private val time: String, private val on: Boolean) : Row(r.key, (88f * Type.k).roundToInt() + 2f) {
        private val n = r.last.number; private val p = book.of(n); private val size = tall - 2f
        override val name = who(r)
        override val about = if (n.isEmpty() || p == null && r.last.name.isEmpty()) "" else People.nice(n)
        override fun open() { if (n.isNotEmpty()) Dial.call(context, n) }
        override val ticks get() = true
        private val face = Act(if (p == null) "Add to Contact" else "View Contact", on = n.isNotEmpty()) { if (p != null) Cards.view(pages, p.id) else if (n.isNotEmpty()) Cards.add(pages, n, r.last.name) }
        override val left get() = face
        private val more = Act(if (on) "Close" else "More") { opened = if (on) null else r.key; list(); if (opened != null) postOnAnimation { reveal(r.key + "s") } }
        override val cells = listOf(more)
        override fun cellAt(x: Float) = if (x < size) face else if (x > W - size) more else null
        override fun acts() = buildList {
            add(Act("View Call Details", "info") { view(r) })
            if (n.isNotEmpty()) {
                add(Act("Copy Number", "copy") { copy(n) }); add(Act("Send Text Message", "chat-circle-text", "M") { Dial.text(context, n) })
                if (p == null) add(Act("Add to Contact", "contact-add") { Cards.add(pages, n, r.last.name) })
                else { p.numbers.filter { it.speaks && !Book.same(it.number, n) }.forEach { o -> add(Act("Call ${o.kind}", "phone") { Dial.call(context, o.number) }) }; add(Act("View Contact", "contact-open") { Cards.view(pages, p.id) }) }
                add(Act("Add to Speed Dial", "favourite-add") { put(n) })
            }
            add(Act("Select More", "list-checks") { opened = null; list(); selectMore(r.key) })
            add(Act("Delete", "trash", "Del", last = true) { delete(listOf(r)) })
        }

        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val k = Type.k; val bright = l.colors.bright; val mid = y + size / 2
            if (on && !lit) { fill.color = if (bright) 0xFFD5E9EF.toInt() else 0xFF14323E.toInt(); c.drawRect(size, y, W, y + size, fill) }
            val faceLit = l.lights(face); val b = book.face(p) { l.invalidate() }
            if (b != null) Type.face(c, b, 0f, y, size) else Type.figure(c, 0f, y, size, bright, ground = if (faceLit || lit) Look.FOCUS else if (bright) 0xFFD5D5D5.toInt() else 0xFF141414.toInt())
            if (faceLit && b != null) { fill.color = Look.FOCUS; fill.style = Paint.Style.STROKE; fill.strokeWidth = 6f; c.drawRect(3f, y + 3f, size - 3f, y + size - 3f, fill); fill.style = Paint.Style.FILL }
            if (l.pressedCell === face) { fill.color = 0x40000000; c.drawRect(0f, y, size, y + size, fill) }
            val x = size + 16f; val end = W - size
            val moreLit = l.lights(more)
            if (moreLit) { fill.color = Look.FOCUS; c.drawRect(end, y, W, y + size, fill) } else if (l.pressedCell === more) { fill.color = if (bright) 0x1A000000 else 0x26FFFFFF; c.drawRect(end, y, W, y + size, fill) }
            if (!choosing) { fill.color = if (lit) 0x40FFFFFF else l.colors.bandRule; c.drawRect(end - 2f, y + 16f, end, y + size - 16f, fill) }
            if (!choosing) { c.save(); if (on) c.rotate(180f, W - size / 2, mid); Look.icon(c, "caret-down", W - size / 2, mid, 40f, if (lit || moreLit) Color.WHITE else l.colors.text); c.restore() }
            val soft = if (lit) 0xD0FFFFFF.toInt() else l.colors.second
            time_.color = soft; c.drawText(time, end - 15f, y + 37f * k, time_)
            val more = if (r.calls.size > 1) "  (${r.calls.size})" else ""
            Type.name.typeface = Look.regular; Type.name.color = if (lit) Color.WHITE else l.colors.text
            val room = end - 15f - time_.measureText(time) - 14f - x - if (more.isEmpty()) 0f else Type.name.measureText(more)
            val s = Look.short(name, Type.name, room); c.drawText(s, 0, s.length, x, y + 39f * k, Type.name)
            if (more.isNotEmpty()) { val at = x + Type.name.measureText(s, 0, s.length); Type.name.color = soft; c.drawText(more, at, y + 39f * k, Type.name) }
            val (icon, ink) = mark(r.last.type, l.colors.second)
            Look.icon(c, icon, x + 15f, y + 64f * k, 32f, if (lit) Color.WHITE else ink)
            val kind = p?.numbers?.firstOrNull { Book.same(it.number, n) }?.kind
            val words = if (r.last.type == CallLog.Calls.REJECTED_TYPE) "Declined" else if (p != null) if (kind.isNullOrEmpty()) People.nice(n) else "$kind: ${People.nice(n)}" else if (r.last.name.isNotEmpty() && n.isNotEmpty()) People.nice(n) else "Unknown"
            Type.text.color = soft; val t = Look.short(words, Type.text, end - 15f - x - 40f); c.drawText(t, 0, t.length, x + 40f, y + 74f * k, Type.text)
        }
    }

    /** The three buttons of an expanded call row. */
    private inner class Strip(r: Run) : Row(r.key + "s", (88f * Type.k).roundToInt() + 2f) {
        private val n = r.last.number
        override val own get() = true
        override val whole get() = false
        override val start get() = if (n.isEmpty()) 0 else 2
        override val cells = listOfNotNull(Act("View Call Details", "info") { view(r) }, if (n.isEmpty()) null else Act("Send Text Message", "chat-circle-text") { Dial.text(context, n) }, if (n.isEmpty()) null else Act("Call", "phone") { Dial.call(context, n) })
        override fun cellAt(x: Float) = cells.getOrNull((x / 240f).toInt())
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val bright = l.colors.bright
            fill.color = if (bright) 0x0D000000 else 0x1AFFFFFF; c.drawRect(0f, y, W, y + tall, fill)
            fill.color = l.colors.rule; c.drawRect(0f, y + tall - 2f, W, y + tall, fill)
            for ((i, a) in cells.withIndex()) {
                val on = l.lights(a); if (on || l.pressedCell === a) { fill.color = if (on) Look.FOCUS else if (bright) 0x1A000000 else 0x26FFFFFF; c.drawRect(i * 240f, y, i * 240f + 240f, y + tall - 2f, fill) }
                else if (i > 0 && !l.lights(cells[i - 1])) { fill.color = l.colors.bandRule; c.drawRect(i * 240f - 1f, y + 16f, i * 240f + 1f, y + tall - 18f, fill) }
                Look.icon(c, a.icon, i * 240f + 120f, y + tall / 2 - 1f, 48f, if (on) Color.WHITE else l.colors.text)
            }
        }
    }
    private val time_ = Look.words(27f, Look.light, 0, Paint.Align.RIGHT)

    private fun delete(l: List<Run>) { if (l.any { it.key == opened }) { opened = null; list() }; for (r in l) fold(r.key) {}; Calls.drop(context, l.flatMap { it.calls }) }

    override fun picked(keys: Set<String>): List<Act> {
        fun l() = Calls.runs(if (missed) all.filter { it.missed } else all).filter { it.key in keys }
        return listOf(Act("Delete", "trash", "Del", keys.isNotEmpty()) { delete(l()) })
    }
    override fun acts(): List<Act> {
        val what = if (missed) "Missed" else "All"; val some = if (missed) all.any { it.missed } else all.isNotEmpty()
        return listOf(Act("To Top", "arrow-line-up") { scroll.to(0f); invalidate() }, Act("To Bottom", "arrow-line-down") { scroll.to(scroll.end); invalidate() },
            Act("Clear $what Call Logs", "clear", on = some) { pages.dialog.ask("Clear Call Logs", if (missed) "Delete all missed calls?" else "Delete all calls?", Act("Cancel") {}, Act("Clear") { Calls.clear(context, missed) }) },
            Act("Select More", "list-checks", on = some) { selectMore(null) })
    }

    override fun back(): Boolean { if (super.back()) return true; if (opened != null) { val k = opened; opened = null; list(); if (at == On.LIST) light(k); return true }; return false }

    /** Typed letters and digits go to the dial pad. */
    override fun letter(code: Int, e: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_DEL || code == KeyEvent.KEYCODE_SPACE) return super.letter(code, e)
        return phone.typed(e)
    }

    companion object {
        /** The icon and color for a call type. */
        fun mark(type: Int, other: Int): Pair<String, Int> = when (type) {
            CallLog.Calls.MISSED_TYPE -> "phone-x-fill" to Dial.RED
            CallLog.Calls.OUTGOING_TYPE -> "phone-outgoing-fill" to Dial.GREEN
            CallLog.Calls.VOICEMAIL_TYPE -> "voicemail-fill" to Look.ACCENT
            CallLog.Calls.REJECTED_TYPE, CallLog.Calls.BLOCKED_TYPE -> "phone-incoming-fill" to other
            else -> "phone-incoming-fill" to Look.ACCENT
        }
    }
}

private class Tile(val name: String, val sub: String, val who: dev.tenshell.people.Person?, val act: Act, val mail: Boolean = false)

/** Four tiles, each 174 wide with 8 between them. */
private class Tiles(key: String, private val tiles: List<Tile>, private val book: Book) : Row(key, 182f) {
    override val own get() = true
    override val whole get() = false
    override val start get() = 0
    override val stays get() = false
    override val cells = tiles.map { it.act }
    override fun cellAt(x: Float) = cells.getOrNull((x / 182f).toInt())
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val bright = l.colors.bright; val p = l.paint
        for ((n, t) in tiles.withIndex()) {
            val x = n * 182f; val on = l.lights(t.act) || l.pressedCell === t.act
            val face = book.face(t.who) { l.invalidate() }
            if (t.mail) {
                if (on) { p.color = Look.FOCUS; c.drawRect(x, y, x + 174f, y + 174f, p) }
                val ink = if (on || !bright) Color.WHITE else 0xFF202020.toInt()
                loops(c, p, x, y, ink); mid.color = ink; c.drawText(t.name, x + 87f, y + 137f, mid); continue
            }
            if (face != null) Type.face(c, face, x, y, 174f) else Type.figure(c, x, y, 174f, bright, ground = if (on) Look.FOCUS else if (bright) 0xFFD5D5D5.toInt() else 0xFF141414.toInt())
            if (on && face != null) { p.color = 0x80087099.toInt(); c.drawRect(x, y, x + 174f, y + 174f, p) }
            if (t.sub.isEmpty() && t.who == null && t.name == "Add Number") { mid.color = if (on || !bright) Color.WHITE else 0xFF202020.toInt(); c.drawText(t.name, x + 87f, y + 137f, mid); continue }
            shade.shader = LinearGradient(0f, y + 84f, 0f, y + 174f, 0, 0xA6000000.toInt(), Shader.TileMode.CLAMP); c.drawRect(x, y + 84f, x + 174f, y + 174f, shade)
            val s = Look.short(t.name, name_, 158f); c.drawText(s, 0, s.length, x + 8f, y + 137f, name_)
            val u = Look.short(t.sub, sub, 158f); c.drawText(u, 0, u.length, x + 8f, y + 164f, sub)
        }
    }
    private fun loops(c: Canvas, p: Paint, x: Float, y: Float, ink: Int) {
        p.color = ink; p.style = Paint.Style.STROKE; p.strokeWidth = 4f; c.drawCircle(x + 60f, y + 72f, 25f, p); c.drawCircle(x + 114f, y + 72f, 25f, p); p.style = Paint.Style.FILL; c.drawRect(x + 60f, y + 95f, x + 114f, y + 99f, p)
    }
    private companion object {
        val mid = Look.text(28f, Look.regular, 0, Paint.Align.CENTER); val name_ = Look.text(28f, Look.regular, Color.WHITE); val sub = Look.text(19f, Look.regular, Color.WHITE); val shade = Paint()
    }
}

/** The All and Missed switch. */
private class Halves(private val missed: Boolean, private val pick: (Boolean) -> Unit) : Row("halves", 84f) {
    override val own get() = true
    override val whole get() = false
    override val start get() = if (missed) 1 else 0
    override val cells = listOf(Act("All") { pick(false) }, Act("Missed") { pick(true) })
    override fun cellAt(x: Float) = cells[if (x < 360f) 0 else 1]
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val bright = l.colors.bright; val p = l.paint; val t = y + 16f
        p.color = if (bright) 0xFFE6E6E6.toInt() else 0xFF282828.toInt(); c.drawRect(16f, t, 704f, t + 55f, p)
        for ((n, a) in cells.withIndex()) {
            val x = 16f + 344f * n; val on = (n == 1) == missed; val f = l.lights(a)
            if (f || l.pressedCell === a || on) { p.color = if (f) Look.FOCUS else if (on) l.colors.surface else 0x4D0092CC; c.drawRect(x + 4f, t + 4f, x + 340f, t + 51f, p) }
            words.color = if (f) Color.WHITE else if (on) Look.ACCENT else l.colors.text; c.drawText(a.name, x + 172f, t + 37f, words)
        }
    }
    private companion object { val words = Look.text(28f, Look.semibold, 0, Paint.Align.CENTER) }
}

private class None(private val missed: Boolean) : Row("none", 300f) {
    override val lights get() = false
    override val stays get() = false
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val bright = l.colors.bright
        Look.icon(c, if (missed) "phone-x-fill" else "phone-fill", 360f, y + 100f, 120f, if (bright) 0xFFB4B4B4.toInt() else 0xFF3C3C3C.toInt())
        words.color = l.colors.text; c.drawText(if (missed) "No Missed Calls" else "No Recent Calls", 360f, y + 218f, words)
    }
    private companion object { val words = Look.words(28f, Look.regular, 0, Paint.Align.CENTER) }
}
