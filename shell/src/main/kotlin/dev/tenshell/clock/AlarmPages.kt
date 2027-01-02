package dev.tenshell.clock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.RingtoneManager
import android.net.Uri
import android.text.format.DateFormat
import android.view.KeyEvent
import dev.tenshell.cal.Words
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Drop
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.Gap
import dev.tenshell.kit.Glide
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Part
import dev.tenshell.kit.Row
import dev.tenshell.kit.Stop
import dev.tenshell.kit.Tick
import dev.tenshell.kit.WheelBox
import dev.tenshell.kit.Wheels
import dev.tenshell.kit.pill
import dev.tenshell.mail.Named
import dev.tenshell.mail.Switch
import dev.tenshell.people.TonesPage
import dev.tenshell.ui.Look
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Locale

/** The alarms with their switches, by id, so a switch moves when it is turned anywhere. */
private val knobs = HashMap<Long, Glide>()
private val time = Look.text(37f, Look.bold, 0); private val title = Look.text(37f, Look.regular, 0); private val small = Look.text(25f, Look.semibold, 0)

/** The days from the first day of the week. */
fun week(): List<DayOfWeek> { val f = Calendar.getInstance().firstDayOfWeek; return (0..6).map { DayOfWeek.of((f + 5 + it) % 7 + 1) } }

/** An alarm with its time, name, days and switch. A press opens it. */
class AlarmRow(private val page: ListPage, val a: Alarm, tall: Float, private val more: Boolean, private val touched: () -> Unit = {}) : Row("alarm${a.id}", tall) {
    private val c = page.context
    private val knob = knobs.getOrPut(a.id) { Glide(if (a.lit) 1f else 0f) {} }
    private val turn = Act(if (a.lit) "Turn Off" else "Turn On") { touched(); Alarms.turn(c, listOf(a.id), !a.lit); if (!a.lit) Alarms.all(c).firstOrNull { it.id == a.id }?.let { page.pages.toast.say(Alarms.until(it.next)) } }
    override val name get() = a.name.ifBlank { "Alarm" }
    override val about get() = Dial.time(c, a.at)
    override val cells = listOf(turn)
    override fun cellAt(x: Float) = if (x > 590f) turn else null
    override val ticks get() = more
    override fun open() = page.pages.push(AlarmPage(c, a))
    override fun acts() = listOfNotNull(Act("Open", "alarm") { open() }, if (a.later > 0) Act("Cancel Snooze", "bell-slash", "Z") { Alarms.unsnooze(c, listOf(a.id)) } else null, if (more) Act("Select More", "list-checks") { page.selectMore(key) } else null, Act("Delete Alarm", "trash", "Del", last = true) { Alarms.delete(c, listOf(a.id)) })
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val to = if (a.lit) 1f else 0f
        if (knob.to != to) { knob.go(to, 215f) { l.invalidate() } }; if (knob.moving) l.postInvalidateOnAnimation()
        val ink = if (lit) Color.WHITE else if (a.lit) l.colors.text else l.colors.second; val t = Dial.time(this.c, a.at); val mid = y + tall / 2 - 1f; val m = mid + if (more) 1f else -13f
        time.color = ink; c.drawText(t, 18f, m - 6f, time); title.color = ink
        Look.short(name, title, 540f - time.measureText(t)).let { c.drawText(it, 0, it.length, 36f + time.measureText(t), m - 6f, title) }
        val words = if (a.later > 0) "Snoozed until ${DateFormat.getTimeFormat(this.c).format(a.later)}" else Alarms.words(a.days)
        if (words.isNotEmpty()) { small.color = if (lit) 0xD0FFFFFF.toInt() else if (a.later > 0) Look.ACCENT else l.colors.second; c.drawText(words, 18f, m + 36f, small) }
        else { var x = 18f; for (d in week()) { val s = d.getDisplayName(TextStyle.SHORT, Locale.getDefault()); small.color = if (d in a.days) (if (lit) Color.WHITE else Look.ACCENT) else if (lit) 0x80FFFFFF.toInt() else 0xFF646464.toInt(); c.drawText(s, x, m + 36f, small); x += small.measureText(s) + 14f } }
        pill(c, l.paint, 652f, mid, knob.at, knob.at, l.lights(turn), l.pressedCell === turn, false)
    }
}

/** All alarms. */
class AlarmsPage(context: Context) : ListPage(context) {
    override val name = "Alarms"
    override val empty = "No alarms"
    override val searches get() = false
    private val heard = { load() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Clock.hear(heard); load() }
    override fun onDetachedFromWindow() { Clock.unhear(heard); super.onDetachedFromWindow() }
    private fun put() = pages.push(AlarmPage(context, Alarm(0, AskActivity.soon())))
    private fun later() = Alarms.all(context).filter { it.later > 0 }.map { it.id }
    private fun load() {
        show(Alarms.all(context).map { AlarmRow(this, it, 112f, true) })
        foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; main = Act("Add Alarm", "plus") { this@AlarmsPage.put() }; right = if (later().isEmpty()) null else Act("Cancel Snooze", "bell-slash") { Alarms.unsnooze(context, later()) }; dots = true; onDots = { pages.menu() } }
    }
    override fun acts() = listOfNotNull(Act("Add Alarm", "plus", "C") { put() }, if (later().isEmpty()) null else Act("Cancel Snooze", "bell-slash") { Alarms.unsnooze(context, later()) }, Act("Select More", "list-checks", on = rows.isNotEmpty()) { selectMore(null) })
    override fun picked(keys: Set<String>): List<Act> { val ids = keys.map { it.removePrefix("alarm").toLong() }; val on = ids.isNotEmpty()
        return listOf(Act("Turn On", "alarm", on = on) { Alarms.turn(context, ids, true) }, Act("Turn Off", "bell-slash", on = on) { Alarms.turn(context, ids, false) }, Act("Delete", "trash", "Del", on = on, last = true) { Alarms.delete(context, ids) }) }
}

/** A row that opens another page, with its value below its name. */
class Way(private val words: String, private val value: () -> String, private val go: () -> Unit) : Part() {
    override val tall = 104f
    override val stops = listOf(Stop(0f, 720f, 0f, 102f, key = this) { go() })
    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; val lit = form.lights(this)
        if (lit || form.presses(this)) { p.color = if (lit) Look.FOCUS else 0x26FFFFFF; c.drawRect(0f, y, 720f, y + 102f, p) }
        ink.color = if (lit) Color.WHITE else form.colors.text; c.drawText(words, 25f, y + 44f, ink)
        low.color = if (lit) 0xD0FFFFFF.toInt() else form.colors.second; val t = Look.short(value(), low, 600f); c.drawText(t, 0, t.length, 25f, y + 80f, low)
        Look.icon(c, "caret-right", 684f, y + 51f, 36f, ink.color)
        p.color = form.colors.rule; c.drawRect(0f, y + 102f, 720f, y + 104f, p)
    }
    private companion object { val ink = Look.text(33f, Look.regular, 0); val low = Look.text(25f, Look.regular, 0) }
}

/** A new alarm with Save, or the options of one that exists, which are kept at once. */
class AlarmPage(context: Context, private val first: Alarm) : FormPage(context) {
    private val new = first.id == 0L
    private var a = first; private var moved = false; private var gone = false
    override val name = if (new) "New Alarm" else "Alarm Options"
    override val plain = !new
    override val changed get() = new && a != first
    private var tone = ""

    private val label = Named(context, "Alarm Name", first.name) { a = a.copy(name = it) }
    private fun turned(n: Int, by: Int): Int { val half = a.at / 720; val h = a.at / 60; val m = a.at % 60
        return when { n == 1 -> h * 60 + (m + by).mod(60); n == 2 -> (a.at + 720 * by).mod(1440); Words.day24 -> (h + by).mod(24) * 60 + m; else -> (half * 12 + (h + by).mod(12)) * 60 + m } }
    private val day24 = DateFormat.is24HourFormat(context)
    private val wheels = Wheels(WheelBox.WIDE, { n, i -> turned(n, i).let { when { n == 1 -> "%02d".format(it % 60); n == 2 -> if (it < 720) "AM" else "PM"; day24 -> "%02d".format(it / 60); else -> "${(it / 60 + 11) % 12 + 1}" } to "" } }, cols = if (day24) 2 else 3) { n, by -> keep(a.copy(at = turned(n, by)), true) }
    private val clock = WheelBox("Alarm Time", { Dial.time(context, a.at) }) { wheels }
    private val naps = (listOf(0, 1, 5, 10, 15, 30) + first.snooze).distinct().sorted()

    init {
        Words.day24 = day24
        parts += Gap(14f); parts += label; parts += Gap(14f); parts += clock
        parts += Drop("Snooze", { naps.map { if (it == 0) "None" else if (it == 1) "1 minute" else "$it minutes" } }, { naps.indexOf(a.snooze) }) { keep(a.copy(snooze = naps[it]), false) }
        parts += Way("Recurrence", { if (a.days.isEmpty()) "Never" else Alarms.words(a.days).ifEmpty { week().filter { it in a.days }.joinToString(" ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) } } }) { pages.push(DaysPage(context, a.days) { keep(a.copy(days = it), true) }) }
        parts += Switch("Vibrate", a.vibrate) { keep(a.copy(vibrate = it), false) }
        parts += Way("Alarm Tone", { tone }) { pages.push(TonesPage(context, a.tone, true) { keep(a.copy(tone = it), false); named() }) }
        arrange(); named(); if (new) { clock.out(); foot.visibility = GONE } else bar()
    }
    override val bottomEdge get() = (if (new) H else FOOT) - lift
    private fun bar(): Unit = foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; middle = null
        left = if (Alarms.all(context).any { it.id == a.id && it.later > 0 }) Act("Cancel Snooze", "bell-slash") { Alarms.unsnooze(context, listOf(a.id)); this@AlarmPage.bar(); foot.invalidate() } else null; right = Act("Delete Alarm", "trash") { delete() } }
    private fun delete() { gone = true; Alarms.delete(context, listOf(a.id)); pages.pop() }
    override fun acts() = if (new) emptyList() else listOf(Act("Delete Alarm", "trash", last = true) { delete() })

    private fun named() { val t = a.tone; Desk.work.execute {
        val s = if (t == "") (if (a.vibrate) "Vibrate Only" else "None") else try { RingtoneManager.getRingtone(context, t?.let(Uri::parse) ?: RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM))?.getTitle(context)?.let { if (t == null) "Default ($it)" else it } } catch (e: RuntimeException) { null } ?: "Default"
        post { tone = s; invalidate() } } }
    /** [timed] is for a change of when it rings, which also turns the alarm on. */
    private fun keep(b: Alarm, timed: Boolean) { a = b; invalidate(); if (new) return; if (timed) { moved = true; a = Alarms.save(context, a.copy(on = true, later = 0)) } else Alarms.detail(context, a) }
    override fun save() { val b = Alarms.save(context, a.copy(name = a.name.trim())); pages.toast.say(Alarms.until(b.next)); pages.pop() }
    override fun left() { super.left(); if (!new && !gone) { Alarms.detail(context, a.copy(name = a.name.trim())); if (moved) pages.post { if (!isAttachedToWindow) Alarms.all(context).firstOrNull { it.id == a.id && it.next > 0 }?.let { pages.toast.say(Alarms.until(it.next)) } } } }
}

/** The days on which an alarm rings. */
class DaysPage(context: Context, private var days: Set<DayOfWeek>, private val got: (Set<DayOfWeek>) -> Unit) : FormPage(context) {
    override val name = "Recurrence"
    override val plain = true
    override fun save() {}
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() } }; list() }
    private fun list() {
        parts.clear(); parts += Tick("Daily", days.size == 7) { set(if (it) DayOfWeek.entries.toSet() else emptySet()) }
        for (d in week()) parts += Tick(d.getDisplayName(TextStyle.FULL_STANDALONE, Locale.getDefault()), d in days) { set(if (it) days + d else days - d) }
        arrange()
    }
    private fun set(d: Set<DayOfWeek>) { val all = days.size == 7 || d.size == 7; days = d; got(d); if (all) post { list() } }
}
