package dev.tenshell.hub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.provider.CallLog
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.KeyEvent
import dev.tenshell.kit.Act
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.people.Book
import dev.tenshell.people.Cards
import dev.tenshell.phone.Call
import dev.tenshell.phone.Calls
import dev.tenshell.phone.CallsPane
import dev.tenshell.phone.Dial
import dev.tenshell.ui.Look
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Date
import kotlin.math.roundToInt

/** The details of calls: who it was, a text to them, each call under its day. [ids] are the ones asked for; without, all with this number. */
class CallPage(context: Context, override val name: String, private val number: String, private val ids: List<Long>? = null) : ListPage(context) {
    override val searches get() = false
    override val top get() = 132f
    private val book = Book.of(context)
    private val who get() = book.of(number)
    private val again: () -> Unit = { foots_(); load() }

    init { foots_() }
    private fun foots_() = foot.set {
        start = Foot.Start.BACK; onStart = { pages.back() }; dots = true; onDots = { pages.menu() }; disc = Dial.GREEN
        left = Act(if (who == null) "Add" else "Contact", if (who == null) "contact-add" else "contact-open", on = number.isNotEmpty()) { person() }
        main = Act("Callback", "phone-fill", on = number.isNotEmpty()) { Dial.call(context, number) }
        right = Act("Text", "chat-circle-text", on = number.isNotEmpty()) { text() }
    }
    private fun person() { if (number.isEmpty()) return; who?.let { Cards.view(pages, it.id) } ?: Cards.add(pages, number, if (name == People.nice(number)) "" else name) }
    private fun text() = pages.push(TalkPage(context, SmsTalk.to(context, listOf(number))))

    override fun onAttachedToWindow() { super.onAttachedToWindow(); book.changed += again }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); book.changed -= again }
    override fun came() = load()

    override fun bar(c: Canvas) {
        val lamp = at == On.HEAD; val bright = colors.bright; val p = who
        fill.color = colors.chrome; c.drawRect(0f, 0f, W, 128f, fill)
        if (lamp) { fill.color = Look.FOCUS; c.drawRect(88f, BAR, W, 128f, fill) }
        val f = book.face(p) { invalidate() }
        if (f != null) Type.face(c, f, 0f, BAR, 88f) else Type.figure(c, 0f, BAR, 88f, bright)
        Look.line(c, 128f, 132f)
        val nice = People.nice(number); val kind = p?.numbers?.firstOrNull { Book.same(it.number, number) }?.kind
        val under = if (number.isEmpty() || name == nice) "" else listOfNotNull(nice, kind).joinToString(", ")
        large.color = if (lamp) Color.WHITE else colors.text; val s = Look.short(p?.name ?: name, large, 600f)
        c.drawText(s, 0, s.length, 104f, if (under.isEmpty()) 97f else 79f, large)
        if (under.isNotEmpty()) { less.color = if (lamp) 0xD0FFFFFF.toInt() else colors.second; c.drawText(Look.short(under, less, 600f).toString(), 104f, 114f, less) }
    }
    override fun tap(x: Float, y: Float) { if (y in BAR..top) person() else super.tap(x, y) }
    override fun toHead() { if (number.isNotEmpty()) { at = On.HEAD; headAt = 0; invalidate() } }
    override fun unfold() = person()

    override fun acts() = if (number.isEmpty()) emptyList() else listOf(Act("Callback", "phone", "L") { Dial.call(context, number) }, Act("Send Text Message", "chat-circle-text", "M") { text() }, Act("Copy Number", "copy") { Notices.copy(context, number); pages.toast.say("Copied") },
        Act(if (who == null) "Add to Contact" else "View Contact", if (who == null) "contact-add" else "contact-open") { person() })

    override fun key(code: Int, e: KeyEvent) = if (code == KeyEvent.KEYCODE_CALL && number.isNotEmpty()) { if (e.repeatCount == 0) Dial.call(context, number); true } else super.key(code, e)

    private fun load(): Unit = Desk.work.execute {
        val l = try { Calls.read(context).filter { if (ids != null) it.id in ids else if (number.isEmpty()) it.number.isEmpty() else Book.same(it.number, number) } } catch (e: Exception) { emptyList() }
        val out = ArrayList<Row>(); var day: LocalDate? = null; val now = LocalDate.now(); val hour = DateFormat.getTimeFormat(context)
        for (x in l) {
            if (x.day != day) { day = x.day; out += Band(day.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(resources.configuration.locales[0], if (day.year == now.year) "EEEEdMMMM" else "EEEEdMMMMyyyy")))) }
            out += One(x, hour.format(Date(x.at)))
        }
        post { show(out) }
    }

    private inner class One(private val x: Call, private val time: String) : Row("call${x.id}", (88f * Type.k).roundToInt().toFloat()) {
        override val name = when (x.type) { CallLog.Calls.MISSED_TYPE -> "Missed Call"; CallLog.Calls.REJECTED_TYPE -> "Declined Call"; CallLog.Calls.OUTGOING_TYPE -> if (x.long > 0) "Outgoing Call" else "Canceled"; CallLog.Calls.VOICEMAIL_TYPE -> "Voicemail"; CallLog.Calls.BLOCKED_TYPE -> "Blocked Call"; else -> "Incoming Call" }
        override val about get() = time
        override fun open() { if (number.isNotEmpty()) Dial.call(context, number) }
        override fun acts() = listOf(Act("Delete", "trash", "Del", last = true) { fold(key) {}; Calls.drop(context, listOf(x)) { postDelayed({ load() }, 220) } })
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val (icon, ink) = CallsPane.mark(x.type, colors.second); val base = y + tall / 2 + 10f * Type.k
            Look.icon(c, icon, 36f, y + tall / 2 - 1f, 40f, if (lit) Color.WHITE else ink)
            what.color = if (lit) Color.WHITE else colors.text; c.drawText(name, 72f, base, what)
            if (x.long > 0) { long.color = what.color; c.drawText("(${DateUtils.formatElapsedTime(x.long).removePrefix("0")})", 72f + what.measureText(name) + 10f, base, long) }
            Type.time.color = if (lit) 0xD0FFFFFF.toInt() else colors.second; c.drawText(time, 704f, base, Type.time)
        }
    }
    private val large = Look.text(36f, Look.regular, 0); private val less = Look.text(26f, Look.light, 0)
    private val what = Look.words(30f, Look.regular, 0); private val long = Look.words(26f, Look.light, 0)
}
