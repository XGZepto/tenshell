package dev.tenshell.cal

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Log
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Mate
import dev.tenshell.kit.Part
import dev.tenshell.kit.Stop
import dev.tenshell.kit.Whom
import dev.tenshell.mail.Choice
import dev.tenshell.mail.Mates
import dev.tenshell.mail.Named
import dev.tenshell.ui.Look
import java.time.Duration
import java.time.LocalDateTime
import dev.tenshell.mail.Words as Notes

/**
 * Adds an event, or changes the one with [id]. [only] is the start of the one time to change of a
 * repeating event, with its end.
 */
class EditPage(context: Context, private val id: Long?, private val given: Draft, private val only: LongArray? = null, private val done: (Long) -> Unit = {}) : FormPage(context) {
    override val name get() = if (id == null) "Add" else "Edit"
    private var d = given; private var before: Draft? = null
    private var cals = listOf<Cal>(); private val cal get() = cals.firstOrNull { it.id == d.cal }
    private var up = false; private var saving = false
    private val now get() = d.copy(title = title.words, place = place.words, notes = notes.field.text.toString(), guests = who.list.map { it.name to it.at })
    override val ready get() = up && !saving && cal != null && if (id == null) title.words.isNotBlank() else changed
    override val changed get() = up && !saving && now != before

    private val title = Named(context, "Subject", given.title) { invalidate() }
    private val place = Named(context, "Location", given.place) { invalidate() }
    private val notes = Notes(context, given.notes, { 160f }) { invalidate() }
    private val noted = Heading()
    private val mates by lazy { Mates(context, this) { pages } }
    private val who: Whom = Whom(context, "Participants", 94f, { q, got -> mates.find(q, got) }, { mates.mate(it) }, { mates.held(it) }, { mates.more { more(it) } }) { invalidate() }
    private fun more(m: Mate) = who.add(m)
    private val time = Two(104f) { pages.push(TimePage(context, d, id, only != null) { d = it; invalidate() }) }
    private val where = Two(104f) { opened = !opened; fold.go(if (opened) 1f else 0f, 200f); lay() }
    private var opened = false; private val fold = Glide { invalidate() }

    init { foot.set { start = Foot.Start.NONE; dots = false }; foot.visibility = GONE }
    override val bottomEdge get() = H - lift

    override fun came() {
        if (up) { invalidate(); return }
        Desk.work.execute {
            val l = try { Diary.cals(context) } catch (e: Exception) { Log.w("tenshell", "calendars", e); emptyList() }
            val f = id?.let { Diary.read(context, it, only?.get(0) ?: 0, only?.get(1) ?: 0) }
            post {
                cals = l.filter { it.writes }; val last = context.getSharedPreferences("cal", 0).getLong("cal", 0)
                d = f?.draft ?: given.copy(cal = (cals.firstOrNull { it.id == last && it.shown } ?: cals.firstOrNull { it.main && it.shown } ?: cals.firstOrNull { it.shown } ?: cals.firstOrNull())?.id ?: 0)
                lay()
                if (f != null) { title.field.fill(d.title); place.field.fill(d.place); notes.field.fill(d.notes); title.turned(title.field, false); place.turned(place.field, false) }
                who.put(d.guests.map { (n, m) -> mates.mate(m).let { k -> if (k.name == k.at && n != m) Mate(m, n, k.kind, k.face, k.good) else k } })
                up = true; lay(); before = now; if (id == null && given.title.isEmpty()) stand(title.field)
                if (cals.isEmpty()) pages.toast.say("No calendar to add to")
            }
        }
    }
    private fun lay() {
        parts.clear(); parts += title; parts += place; if (cal?.local == false && only == null) parts += who; parts += time; parts += where
        if (opened) {
            if (id == null && cals.size > 1) parts += Choice("Calendar", cals.map { if (it.name == it.account) it.name else "${it.name} (${it.account})" }, cals.indexOfFirst { it.id == d.cal }) { d = d.copy(cal = cals[it].id); postDelayed({ lay() }, 400) }
            parts += Choice("Show As", SHOWN, d.show.coerceIn(0, 2)) { d = d.copy(show = it) }
            val l = bells(d.remind, d.all); parts += Choice("Reminder", l.map { Words.before(it, d.all) }, l.indexOf(d.remind)) { d = d.copy(remind = l[it]) }
        }
        val last = parts.last(); parts += noted; parts += notes; arrange(); if (opened) reveal(last)
    }

    override fun save() {
        if (!ready) return
        who.settle(); val to = now; saving = true; invalidate()
        if (id == null) context.getSharedPreferences("cal", 0).edit().putLong("cal", to.cal).apply()
        Desk.work.execute {
            val at = try { Diary.save(context, to, id, only?.get(0)) } catch (e: Exception) { Log.w("tenshell", "save event", e); -1L }
            post { saving = false; if (at < 0) pages.toast.say("Not saved") else { before = now; pages.pop(); done(at) } }
        }
    }
    override fun acts() = listOf(Act("Save", "save", on = ready) { save() }, Act("Cancel", "cancel") { cancel() })

    /** The time row and the calendar row, two lines each. */
    private inner class Two(override val tall: Float, private val go: () -> Unit) : Part() {
        override val stops = listOf(Stop(0f, 720f, 0f, tall - 2f, key = this) { go() })
        override fun draw(c: Canvas, y: Float) {
            val p = paint; val lit = lights(this); if (lit) { p.color = Look.FOCUS; c.drawRect(0f, y, 720f, y + tall - 2f, p) } else if (presses(this)) { p.color = press; c.drawRect(0f, y, 720f, y + tall - 2f, p) }
            val ink = if (lit) Color.WHITE else colors.text; large.color = ink; small.color = if (lit) 0xD0FFFFFF.toInt() else colors.second
            val (a, b) = if (this === time) Words.whole(d.from, d.to, d.all) else (cal?.let { if (it.name == it.account) it.name else "${it.name} (${it.account})" } ?: "No Calendar") to "${SHOWN[d.show.coerceIn(0, 2)]}, ${Words.before(d.remind, d.all)}"
            var x = 20f; if (this === where) { p.color = cal?.colour ?: colors.second; c.drawCircle(28f, y + 39f, 11f, p); x = 50f }
            val t = Look.short(a, large, 620f - x); c.drawText(t, 0, t.length, x, y + 46f, large)
            val under = d.rule?.takeIf { this === time && only == null }?.words(d.from.toLocalDate())?.let { "$b. $it" } ?: b
            val s = Look.short(under, small, 640f - x); c.drawText(s, 0, s.length, x, y + 82f, small)
            val turn = if (this === where) 180f * fold.at else -90f
            c.save(); c.rotate(turn, 681f, y + 51f); p.color = ink; p.strokeWidth = 4f; p.strokeCap = Paint.Cap.ROUND; c.drawLine(669f, y + 45f, 681f, y + 57f, p); c.drawLine(681f, y + 57f, 693f, y + 45f, p); p.strokeCap = Paint.Cap.BUTT; c.restore()
            p.color = colors.bandRule; c.drawRect(0f, y + tall - 2f, 720f, y + tall, p)
        }
    }
    private inner class Heading : Part() { override val tall = 34f; override fun draw(c: Canvas, y: Float) { word.color = if (colors.bright) 0xFF555555.toInt() else 0xFFA0A0A0.toInt(); c.drawText("Notes", 16f, y + 30f, word) } }

    companion object {
        val SHOWN = listOf("Busy", "Free", "Tentative")
        /** The reminders to choose from, with the current one. */
        fun bells(now: Int?, all: Boolean): List<Int?> = (listOf(null, now) + if (all) listOf(0, 900, 1440, 2880, 10080) else listOf(0, 5, 10, 15, 30, 60, 120, 1440, 10080)).distinct().sortedBy { it ?: -1 }
        /** A new event of an hour on [at], from the next half hour when no time is given. */
        fun fresh(at: LocalDateTime?, long: Long = 60): Draft { val t = at ?: LocalDateTime.now().withSecond(0).withNano(0).let { it.plusMinutes(30L - it.minute % 30) }; return Draft(from = t, to = t.plus(Duration.ofMinutes(long))) }
        private val large = Look.text(32f, Look.regular, 0); private val small = Look.text(26f, Look.light, 0); private val word = Look.text(24f, Look.lightItalic, 0)
    }
}
