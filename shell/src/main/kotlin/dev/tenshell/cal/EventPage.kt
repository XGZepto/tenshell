package dev.tenshell.cal

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.provider.CalendarContract.Attendees
import android.text.Layout
import android.text.StaticLayout
import android.view.KeyEvent
import dev.tenshell.hub.Notices
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Held
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Pages
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.mail.Whose
import dev.tenshell.mail.WritePage
import dev.tenshell.people.Cards
import dev.tenshell.system.Go
import dev.tenshell.texts.Files
import dev.tenshell.ui.Look
import java.io.File

/** What can be done with an event, from its page and from the menus of the views. */
class Deeds(private val context: Context, private val pages: () -> Pages, private val changed: () -> Unit = {}) {
    private fun work(f: () -> Unit) = Desk.work.execute { try { f() } catch (e: Exception) { android.util.Log.w("tenshell", "calendar", e); context.mainExecutor.execute { pages().toast.say("Not saved") } }; context.mainExecutor.execute(changed) }
    /** Asks whether a change is for one time or for all of a repeating event. */
    private fun which(what: String, series: Boolean, go: (Boolean) -> Unit) { if (!series) go(false) else pages().dialog.ask(what, "This event repeats.", Act("All Events") { go(false) }, Act("This Event") { go(true) }, Act("Cancel") {}) }

    fun edit(id: Long, begin: Long, end: Long, series: Boolean, done: (Long, Boolean) -> Unit = { _, _ -> }) = which("Edit", series) { one -> pages().push(EditPage(context, id, EditPage.fresh(null), if (one) longArrayOf(begin, end) else null) { done(it, one) }) }
    fun delete(id: Long, begin: Long, series: Boolean, name: String, done: () -> Unit = {}) {
        fun go(one: Boolean) { done(); work { Diary.delete(context, id, if (one) begin else null) } }
        if (series) which("Delete", true, ::go) else pages().dialog.ask("Delete", "Delete $name?", Act("Cancel") {}, Act("Delete") { go(false) })
    }
    fun showAs(id: Long, now: Int) = pages().menu.open(Held("Show As", "", EditPage.SHOWN.mapIndexed { n, s -> Act(s, if (n == now) "check" else "square") { work { Diary.show(context, id, n) } } }), emptyList())
    fun remind(id: Long, now: Int?, all: Boolean) = pages().menu.open(Held("Reminder", "", EditPage.bells(now, all).map { m -> Act(Words.before(m, all), if (m == now) "check" else if (m == null) "bell-slash" else "bell") { work { Diary.remind(context, id, m) } } }), emptyList())
    fun answer(f: Full) = pages().menu.open(Held("Respond", "", listOf(Triple("Accept", "check", Attendees.ATTENDEE_STATUS_ACCEPTED), Triple("Tentative", "clock", Attendees.ATTENDEE_STATUS_TENTATIVE), Triple("Decline", "x", Attendees.ATTENDEE_STATUS_DECLINED)).map { (s, i, n) -> Act(s, i, on = f.answer != n) { work { Diary.answer(context, f, n) } } }), emptyList())
    fun share(id: Long, begin: Long, end: Long) = Desk.work.execute {
        val f = Diary.read(context, id, begin, end) ?: return@execute
        val at = File(context.cacheDir, "events").apply { mkdirs() }.resolve(f.draft.title.replace(Regex("[^\\p{L}\\p{N} ]"), "").trim().take(40).ifEmpty { "Event" } + ".ics"); at.writeText(Ics.write(f.draft, "$id-$begin@tenshell"))
        val i = Intent(Intent.ACTION_SEND).setType("text/calendar").putExtra(Intent.EXTRA_STREAM, Files.uri(at)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.mainExecutor.execute { try { context.startActivity(Intent.createChooser(i, null), Go.plain()) } catch (e: Exception) {} }
    }
}

/** An event's page: the details, and the people invited. */
class EventPage(context: Context, private var id: Long, private var begin: Long = 0, private var end: Long = 0) : ListPage(context) {
    override val name = ""
    override val searches get() = false
    override val empty get() = if (f == null) "" else "No Participants"
    private var f: Full? = null
    private var tab = 0; private var touched = -1
    private val deeds = Deeds(context, { pages }) { load() }

    init { buttons() }
    private fun buttons() {
        val e = f; val invited = e != null && e.answer != Attendees.ATTENDEE_STATUS_NONE && e.guests.any { it.leads && !it.mail.equals(e.cal?.owner, true) }
        foot.set {
            start = Foot.Start.BACK; onStart = { pages.back() }; dots = true; onDots = { pages.menu() }
            left = if (e == null) null else if (invited) Act("Respond", "calendar-check") { deeds.answer(e) } else Act(EditPage.SHOWN[e.draft.show.coerceIn(0, 2)], "stop", on = e.writes) { deeds.showAs(this@EventPage.id, e.draft.show) }
            main = if (e?.writes == true) Act("Edit", "pencil-simple-fill") { edit() } else null
            right = if (e == null) null else Act(Words.before(e.draft.remind, e.draft.all), if (e.draft.remind == null) "bell-slash-fill" else "bell-fill", on = e.cal?.writes == true) { deeds.remind(this@EventPage.id, e.draft.remind, e.draft.all) }
        }
    }
    override fun came() = load()
    override fun seen() = load()
    private fun load() = Desk.work.execute { val x = try { Diary.read(context, id, begin, end) } catch (e: Exception) { null }; post { if (x == null) { if (onTop) { pages.toast.say("This event is gone"); pages.back() }; return@post }; f = x; buttons(); list() } }
    private fun edit() { val e = f ?: return; deeds.edit(id, begin.takeIf { it > 0 } ?: Ev.ms(e.draft.from, e.draft.all, ZONE), Ev.ms(e.draft.to, e.draft.all, ZONE), e.series) { now, one -> id = now; if (!one || now != id) { begin = 0; end = 0 }; load() } }
    private fun gone() { val e = f ?: return; deeds.delete(id, begin.takeIf { it > 0 } ?: Ev.ms(e.draft.from, e.draft.all, ZONE), e.series, e.draft.title.ifBlank { "this event" }) { f = null; pages.pop() } }

    private fun start(i: Intent) { try { context.startActivity(i, Go.plain()) } catch (e: Exception) { pages.toast.say("No app for this") } }
    private fun web(u: String) = start(Intent(Intent.ACTION_VIEW, Uri.parse(if ("://" in u) u else "https://$u")))
    private fun copy(t: String) = Act("Copy", "copy") { Notices.copy(context, t); pages.toast.say("Copied") }

    private fun list() {
        val e = f ?: return; val d = e.draft
        if (tab == 1) { show(e.guests.sortedByDescending { it.leads }.map { PersonRow(it) }); return }
        val out = ArrayList<Row>()
        out += TitleRow(d.title.ifBlank { "No Title" })
        val (a, b) = Words.whole(d.from, d.to, d.all); val rule = d.rule?.words(d.from.toLocalDate())
        out += Info("time", null, a, listOfNotNull(b, rule), bold = true, tile = d.from.dayOfMonth, ink = e.colour)
        for ((n, u) in LINK.findAll(d.place + "\n" + d.notes).map { it.value.trimEnd('.', ',', ')', '>', '"') }.distinct().take(4).withIndex()) out += Info("link$n", if (MEET.containsMatchIn(u)) "video-camera-fill" else "globe", if (MEET.containsMatchIn(u)) "Join Meeting" else u.removePrefix("https://").removePrefix("http://"), if (MEET.containsMatchIn(u)) listOf(u.removePrefix("https://")) else emptyList(), ink = Look.ACCENT, held = { listOf(copy(u)) }) { web(u) }
        if (d.place.isNotBlank() && !LINK.matches(d.place.trim())) out += Info("place", "map-pin-fill", d.place, emptyList(), ink = Look.ACCENT, held = { listOf(copy(d.place)) }) { start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(d.place.replace('\n', ' '))))) }
        out += Info("cal", "square", e.cal?.let { if (it.name == it.account) it.name else "${it.name} (${it.account})" } ?: "Calendar", listOf("Status: " + when (e.answer) { Attendees.ATTENDEE_STATUS_DECLINED -> "Declined"; Attendees.ATTENDEE_STATUS_TENTATIVE -> "Tentative"; Attendees.ATTENDEE_STATUS_INVITED -> "Not Answered"; else -> EditPage.SHOWN[d.show.coerceIn(0, 2)] }), ink = e.colour)
        out += Info("bell", "bell-fill", if (e.reminders.isEmpty()) "No Reminder" else e.reminders.joinToString(", ") { Words.before(it, d.all) }, emptyList(), ink = 0xFFF5B81B.toInt())
        if (d.notes.isNotBlank()) out += NoteRow(d.notes)
        show(out)
    }

    override fun acts(): List<Act> {
        val e = f ?: return emptyList(); val mails = e.guests.map { it.mail }.filter { Whose.good(it) && !it.equals(e.cal?.owner, true) }
        return listOfNotNull(Act("Edit", "pencil-simple", "E", on = e.writes) { edit() }, Act("Share", "share-network") { deeds.share(id, begin, end) },
            if (mails.isEmpty()) null else Act("Email Participants", "envelope-simple") { pages.push(WritePage(context, null, to = mails.map { Whose("", it) })) },
            Act("Duplicate", "copy") { pages.push(EditPage(context, null, e.draft)) }, Act("Delete", "trash", "Del", on = e.cal?.writes == true, last = true) { gone() })
    }

    override fun letter(code: Int, e: KeyEvent): Boolean {
        if (e.repeatCount == 0) when (code) { KeyEvent.KEYCODE_E -> if (f?.writes == true) { edit(); return true }; KeyEvent.KEYCODE_DEL -> if (f?.cal?.writes == true) { gone(); return true }; KeyEvent.KEYCODE_P -> { turn(1 - tab); return true } }
        return super.letter(code, e)
    }

    // ---- Tabs

    override fun bar(c: Canvas) {
        head(c); val n = f?.guests?.size ?: 0
        for ((i, w) in listOf("Details", "People ($n)").withIndex()) {
            val x = 10f + 350f * i; val lit = at == On.HEAD && headAt == i
            fill.color = if (lit) Look.FOCUS else if (i == tab) (if (colors.bright) Color.WHITE else Color.BLACK) else if (i == touched) 0x1A808080 else 0; c.drawRect(x, 50f, x + 350f, 106f, fill)
            seg.color = if (lit) Color.WHITE else if (i == tab) Look.ACCENT else colors.text; c.drawText(w, x + 175f, 88f, seg)
        }
    }
    private fun turn(n: Int) { if (n == tab) return; tab = n; scroll.to(0f); light(null); list() }
    override fun tap(x: Float, y: Float) { if (y < TOP) { if (y > BAR) turn(if (x < W / 2) 0 else 1) } else super.tap(x, y) }
    override fun toHead() { at = On.HEAD; headAt = tab; invalidate() }
    override fun key(code: Int, e: KeyEvent): Boolean {
        if (at == On.HEAD) when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> { headAt = 0; invalidate(); return true }; KeyEvent.KEYCODE_DPAD_RIGHT -> { headAt = 1; invalidate(); return true } }
        return super.key(code, e)
    }
    override fun keyUp(code: Int, e: KeyEvent): Boolean { if (at == On.HEAD && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) { turn(headAt); return true }; return super.keyUp(code, e) }

    // ---- Rows

    private fun lines(s: String, p: android.text.TextPaint, wide: Int, most: Int = 99) = StaticLayout.Builder.obtain(s, 0, s.length, p, wide).setAlignment(Layout.Alignment.ALIGN_NORMAL).setMaxLines(most).setEllipsize(android.text.TextUtils.TruncateAt.END).setIncludePad(false).build()
    private fun put(c: Canvas, l: StaticLayout, x: Float, y: Float, ink: Int) { l.paint.color = ink; c.save(); c.translate(x, y); l.draw(c); c.restore() }

    private inner class TitleRow(private val words: String, private val l: StaticLayout = lines(words, subject, 680)) : Row("title", l.height + 34f) {
        override val lights get() = false
        override val stays get() = false
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) { put(c, this.l, 24f, y + 15f, colors.text); l.paint.color = colors.rule; c.drawRect(0f, y + tall - 2f, W, y + tall, l.paint) }
    }
    private inner class Info(key: String, private val icon: String?, private val first: String, private val more: List<String>, private val bold: Boolean = false, private val tile: Int = 0, private val ink: Int, private val held: () -> List<Act> = { emptyList() },
        private val a: StaticLayout = lines(first, if (bold) strong else plain, 590, 4), private val b: List<StaticLayout> = more.map { lines(it, plain, 590, 3) }, private val go: (() -> Unit)? = null) : Row(key, maxOf(90f, a.height + b.sumOf { it.height } + 26f)) {
        override val name get() = first
        override val about get() = more.firstOrNull().orEmpty()
        override val lights get() = go != null
        override val stays get() = false
        override fun open() { go?.invoke() }
        override fun acts() = held()
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val p = l.paint; val text = if (lit) Color.WHITE else colors.text; var t = y + (tall - 2f - a.height - b.sumOf { it.height }) / 2; val mid = y + tall / 2 - 1f
            put(c, a, 97f, t, text); t += a.height; for (x in b) { put(c, x, 97f, t, if (lit) Color.WHITE else text); t += x.height }
            if (tile > 0) { p.color = ink; c.drawRect(17f, mid - 31f, 79f, mid + 31f, p); p.color = Color.WHITE; for (i in 0..8) c.drawRect(24f + i * 6f, mid - 23f, 27f + i * 6f, mid - 20f, p); day.color = Color.WHITE; c.drawText("$tile", 48f, mid + 21f, day) }
            else if (icon == "square") { p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = ink; c.drawRect(31f, mid - 17f, 65f, mid + 17f, p); p.style = Paint.Style.FILL; c.drawRect(36f, mid - 12f, 60f, mid + 12f, p) }
            else icon?.let { Look.icon(c, it, 48f, mid, 46f, if (lit) Color.WHITE else ink) }
            if (!lights) { p.color = colors.rule; c.drawRect(0f, y + tall - 2f, W, y + tall, p) }
        }
    }
    private inner class NoteRow(private val words: String, private val l: StaticLayout = lines(words, plain, 680)) : Row("notes", l.height + 84f) {
        override val name get() = "Notes"
        override fun acts() = listOf(copy(words))
        override val own get() = true
        override val stays get() = false
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) { if (lit) { l.paint.color = Look.FOCUS; c.drawRect(0f, y, 6f, y + tall, l.paint) }; Type.band.color = colors.second; c.drawText("Notes", 18f, y + 30f, Type.band); l.paint.color = colors.bandRule; c.drawRect(0f, y + 38f, W, y + 41f, l.paint); put(c, this.l, 20f, y + 56f, colors.text) }
    }
    private inner class PersonRow(private val g: Guest) : Row("who${g.mail}${g.name}", 90f) {
        override val name get() = g.name.ifBlank { g.mail }
        override val about get() = g.mail
        private fun view() = Desk.work.execute { val one = dev.tenshell.hub.People.of(context, g.mail); post { if (one != null) Cards.view(pages, one.id) else Cards.add(pages, g.mail, g.name, true) } }
        override fun open() { view() }
        override fun acts() = listOf(Act("Email", "envelope-simple", on = Whose.good(g.mail)) { pages.push(WritePage(context, null, to = listOf(Whose(g.name, g.mail)))) }, copy(g.mail))
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val (i, ink, how) = when { g.leads -> Triple("star-fill", Look.ACCENT, "Organizer"); g.answer == Attendees.ATTENDEE_STATUS_ACCEPTED -> Triple("check-bold", 0xFF4B9E28.toInt(), "Accepted"); g.answer == Attendees.ATTENDEE_STATUS_DECLINED -> Triple("x-bold", 0xFFD9282D.toInt(), "Declined"); g.answer == Attendees.ATTENDEE_STATUS_TENTATIVE -> Triple("clock-fill", 0xFFF5B81B.toInt(), "Tentative"); else -> Triple("user-fill", colors.second, "Not Answered") }
            Look.icon(c, i, 48f, y + 44f, 40f, if (lit) Color.WHITE else ink)
            plain.color = if (lit) Color.WHITE else colors.text; val t = Look.short(name, plain, 590f); c.drawText(t, 0, t.length, 97f, y + 39f, plain)
            soft.color = if (lit) 0xD0FFFFFF.toInt() else colors.second; val s = Look.short(if (g.name.isBlank()) how else "$how, ${g.mail}", soft, 590f); c.drawText(s, 0, s.length, 97f, y + 72f, soft)
        }
    }

    private companion object {
        val ZONE: java.time.ZoneId get() = java.time.ZoneId.systemDefault()
        val LINK = Regex("https?://\\S+"); val MEET = Regex("meet\\.google\\.com|zoom\\.us/|teams\\.(microsoft|live)\\.com|webex\\.com|whereby\\.com|voovmeeting|meeting\\.tencent")
        val subject = Look.words(34f, Look.semibold, 0); val strong = Look.words(29f, Look.bold, 0); val plain = Look.words(28f, Look.regular, 0); val soft = Look.words(24f, Look.regular, 0); val day = Look.text(36f, Look.bold, 0, Paint.Align.CENTER); val seg = Look.text(28f, Look.semibold, 0, Paint.Align.CENTER)
    }
}
