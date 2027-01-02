package dev.tenshell.cal

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.CalendarContract.Attendees
import android.text.StaticLayout
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import dev.tenshell.kit.Act
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Entry
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Held
import dev.tenshell.kit.Inside
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.kit.dateWheels
import dev.tenshell.system.Below
import dev.tenshell.system.Go
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The calendar by day, week, month or as a list, as in BlackBerry 10. */
class CalendarPage(context: Context) : ListPage(context) {
    private enum class View { MONTH, WEEK, DAY, AGENDA }
    private val kept = context.getSharedPreferences("cal", 0)
    private var view = View.entries[kept.getInt("view", 2).coerceIn(0, 3)]
    private var day: LocalDate = LocalDate.now()
    private val deeds = Deeds(context, { pages })
    override val name get() = "Calendar"
    override val hint = "Search calendar events"
    private val own get() = !searching && (view == View.DAY || view == View.WEEK || view == View.MONTH && open.to == 0f)

    // ---- Events

    private var known = HashMap<LocalDate, List<Ev>>(); private var from = LocalDate.MAX; private var to = LocalDate.MIN
    private var turn = 0
    private fun of(d: LocalDate) = known[d].orEmpty()
    /** Reads the events around the shown day when the ones it has do not reach far enough. */
    private fun need(again: Boolean = false) {
        if (!again && day.minusDays(45) >= from && day.plusDays(45) <= to) return
        val a = day.minusDays(100); val b = day.plusDays(100); val n = ++turn
        Desk.work.execute {
            val l = try { Diary.between(context, a, b) } catch (e: Exception) { Log.w("tenshell", "events", e); emptyList() }
            val m = HashMap<LocalDate, ArrayList<Ev>>(); for (e in l) { var d = maxOf(e.first, a); val z = minOf(e.last, b); while (d <= z) { m.getOrPut(d) { ArrayList() } += e; d = d.plusDays(1) } }
            post { if (n == turn) { known = HashMap(m); from = a; to = b; list(); invalidate() } }
        }
    }
    private val eyes = object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) { removeCallbacks(reread); postDelayed(reread, 250) } }
    private val reread = Runnable { need(true); if (searching) searched(words) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); context.contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, eyes); post(minute) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); context.contentResolver.unregisterContentObserver(eyes); removeCallbacks(minute) }
    /** Moves the line for the current time, and today. */
    private var today = LocalDate.now()
    private val minute = object : Runnable { override fun run() { val now = LocalDate.now(); if (now != today) { if (day == today) day = now; today = now; need(); list() }; invalidate(); postDelayed(this, 60_000L - System.currentTimeMillis() % 60_000) } }
    override fun came() { Words.day24 = android.text.format.DateFormat.is24HourFormat(context); need(known.isEmpty()); list() }
    override fun seen() { Words.day24 = android.text.format.DateFormat.is24HourFormat(context); today = LocalDate.now(); need(); invalidate() }

    // ---- Bars and menus

    init {
        foot.set {
            start = Foot.Start.PANEL; onStart = { slide(if (panelOut) 0f else OPEN) }; dots = true; onDots = { pages.menu() }
            left = Act("Search", "magnifying-glass") { search(true) }; main = Act("Add", "plus") { add() }; right = Act("Go to Date", "calendar-check") { dated() }
        }
    }
    override val entry get() = view.name
    override fun entries() = listOf("Month", "Week", "Day", "Agenda").mapIndexed { n, s -> Entry(View.entries[n].name, "list", s, glyph = GLYPHS[n]) { look(View.entries[n]) } }
    private fun look(v: View) {
        if (searching) search(false)
        if (v == view) return
        view = v; kept.edit().putInt("view", v.ordinal).apply(); spot = null; fresh = null; open.set(0f); page.set(0f); flow.set(0f); hide.set(0f); unfold.set(0f)
        if (v == View.DAY || v == View.WEEK) start()
        list(); light(null); invalidate()
    }
    override fun acts() = listOf(Act("Search", "magnifying-glass", "S") { search(true) }, Act("Add", "plus", "C") { add() }, Act("Go to Date", "calendar-check", "G") { dated() }, Act("Today", "calendar-blank", "T") { go(today) },
        Act("Add Alarm", "alarm") { try { context.startActivity(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS), Go.plain()) } catch (e: Exception) {} }, Act("Calendars", "list-checks") { pages.push(CalsPage(context)) })
    private fun acts(e: Ev): List<Act> = listOf(Act("Open", "calendar-blank") { open(e) }, Act("Edit", "pencil-simple", "E", on = e.writes) { deeds.edit(e.id, e.begin, e.end, e.repeats) }, Act("Share", "share-network") { deeds.share(e.id, e.begin, e.end) },
        Act("Delete", "trash", "Del", on = e.writes, last = true) { deeds.delete(e.id, e.begin, e.repeats, e.name) })
    private fun held(e: Ev) = Held(e.name, e.times, acts(e))
    private fun open(e: Ev) = pages.push(EventPage(context, e.id, e.begin, e.end))
    private fun add(at: LocalDateTime? = null) {
        val t = at ?: if (day == today) null else day.atTime(9, 0); pages.push(EditPage(context, null, EditPage.fresh(t))); fresh = null
    }
    /** Shows a new event on its day. */
    fun go(d: LocalDate) { page.stop(); flow.stop(); page.set(0f); flow.set(0f); day = d; spot = null; fresh = null; need(); if (view == View.DAY || view == View.WEEK) start(); scroll.to(0f); list(); invalidate() }
    fun open(id: Long, a: Long, b: Long) = pages.push(EventPage(context, id, a, b), true)

    private fun dated() {
        var at = day; val w = dateWheels(620f, { at }) { at = it }; w.inside = 0
        val body = object : Inside {
            override val tall = 242f
            override fun draw(c: Canvas, x: Float, y: Float) = w.draw(c, x, y, true, -1, grey = false)
            private var last = 0f; private var y0 = 0f; private var drags = false; private val v = VelocityTracker.obtain()
            override fun touch(e: MotionEvent, x: Float, y: Float) { if (e.actionMasked == MotionEvent.ACTION_DOWN) v.clear(); v.addMovement(e); when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { w.inside = -1; w.grab(x); last = y; y0 = y; drags = false }
                MotionEvent.ACTION_MOVE -> { if (!drags && abs(y - y0) > 12) { drags = true; last = y }; if (drags) { w.drag(y - last); last = y } }
                else -> if (drags) { v.computeCurrentVelocity(1000); w.let(v.yVelocity) } else w.tap(y)
            } }
            override fun key(code: Int): Boolean = when (code) {
                0 -> { w.inside = 0; true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { w.inside = max(0, w.inside - 1); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (w.inside < 2) { w.inside++; true } else { w.inside = -1; false }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { if (w.inside < 0) w.inside = 0; w.key(code) }
                else -> { w.inside = -1; false }
            }
            override fun step(now: Long) = w.step(now)
        }
        pages.dialog.ask("Go to Date", body, Act("Cancel") {}, Act("Go") { go(at) }, Act("Today") { go(today) })
    }

    // ---- Search, in the year before and the two years after today

    override fun searched(words: String) {
        if (!searching) { list(); return }
        if (words.isBlank()) { show(emptyList()); return }
        val n = ++turn2
        Desk.work.execute {
            val l = try { Diary.between(context, today.minusYears(1), today.plusYears(2), words) } catch (e: Exception) { emptyList() }
            val near = l.filter { it.last >= today } + l.filter { it.last < today }.asReversed(); val seen = HashMap<Long, Int>()
            // A repeating event shows its next three times.
            val some = near.filter { e -> (seen.merge(e.id, 1, Int::plus) ?: 0) <= 3 }.take(200)
            post { if (n == turn2 && searching) show(listOf<Row>(Band(if (some.isEmpty()) "No events found" else "Events found: ${some.size}")) + some.map { EvRow(it, it.first, dated = true) }) }
        }
    }
    private var turn2 = 0
    override val empty get() = when { searching -> if (words.isBlank()) "Search subjects, locations and notes" else ""; view == View.AGENDA && known.isNotEmpty() -> "Your schedule is free."; view == View.MONTH -> "No Events"; else -> "" }

    // ---- Rows: a week in the Agenda, and the day's events under the month

    private val week get() = Words.first(day)
    private fun agenda(w: LocalDate): List<Row> = (0..6L).map { w.plusDays(it) }.flatMap { d -> val l = of(d); if (l.isEmpty()) emptyList() else { val k = Ev.clashes(l); listOf<Row>(DayBand(d)) + l.map { EvRow(it, d, clash = it.key in k) } } }
    private fun list() { if (!searching) show(when (view) { View.AGENDA -> agenda(week); View.MONTH -> of(day).let { l -> val k = Ev.clashes(l); l.map { EvRow(it, day, clash = it.key in k) } }; else -> emptyList() }) }

    private inner class DayBand(private val d: LocalDate) : Row("day$d", (40f * Type.k).roundToInt().toFloat()) {
        override val lights get() = false
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            fill.color = colors.surface; c.drawRect(0f, y, W, y + tall - 3f, fill)
            Type.band.color = if (d == today) Look.ACCENT else colors.second; c.drawText(if (d == today) "Today" else Words.weekday(d), 18f, y + 28f * Type.k, Type.band)
            Type.time.color = colors.second; c.drawText(Words.short(d), 702f, y + 28f * Type.k, Type.time)
            fill.color = colors.bandRule; c.drawRect(0f, y + tall - 3f, W, y + tall, fill)
        }
    }
    private inner class EvRow(private val e: Ev, private val d: LocalDate, private val clash: Boolean = false, private val dated: Boolean = false) : Row("${e.key}/$d", (105f * Type.k).roundToInt().toFloat()) {
        override val name get() = e.name
        override val about get() = e.times
        override fun open() = open(e)
        override fun acts() = acts(e)
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val k = Type.k; val past = e.to < LocalDateTime.now(); val text = if (lit) Color.WHITE else if (past) colors.second else colors.text; val soft = if (lit) 0xD0FFFFFF.toInt() else colors.second
            if (clash) { fill.color = 0xFFF0141E.toInt(); c.drawRect(0f, y, 4f, y + tall - 2f, fill) }
            val (a, b) = if (dated) Words.short(d) to if (e.whole) "All Day" else Words.time(e.from.toLocalTime()) else if (e.whole || e.first < d && e.last > d) "All Day" to "" else (if (e.first < d) "" else Words.time(e.from.toLocalTime())) to if (e.last > d) "" else Words.time(e.to.toLocalTime())
            began.color = text; ended.color = soft
            if (b.isEmpty()) c.drawText(a, 152f, y + 61f * k, began) else if (a.isEmpty()) c.drawText(b, 152f, y + 61f * k, ended) else { c.drawText(a, 152f, y + 44f * k, began); c.drawText(b, 152f, y + 78f * k, ended) }
            fill.color = if (lit) Color.WHITE else e.colour; c.drawCircle(175f, y + 52f * k, 8f, fill)
            val icons = listOfNotNull(if (e.repeats) "repeat" else null, if (!e.reminds) "bell-slash-fill" else null); var right = 700f
            for (i in icons) { Look.icon(c, i, right - 16f, y + 52f * k, 32f, if (lit) Color.WHITE else soft); right -= 42f }
            Type.name.typeface = Look.regular; Type.name.color = text; Type.name.isStrikeThruText = e.answer == Attendees.ATTENDEE_STATUS_DECLINED
            val t = Look.short(e.name, Type.name, right - 210f); c.drawText(t, 0, t.length, 201f, y + (if (e.place.isBlank()) 64f else 47f) * k, Type.name); Type.name.isStrikeThruText = false
            if (e.place.isNotBlank()) { Type.text.color = soft; val s = Look.short(e.place.replace('\n', ' '), Type.text, right - 210f); c.drawText(s, 0, s.length, 201f, y + 84f * k, Type.text) }
        }
    }

    // ---- Places on the screen

    /** How much of the title has gone up with the hours. */
    private val hide = Glide { invalidate() }
    /** The sideways way to the day or week before or after, and how many days that is. */
    private val page: Glide = Glide { invalidate() }; private var unit = 1L
    /** The way down the weeks of the month view. */
    private val flow = Glide { invalidate() }
    /** How far the day's events are pulled up over the month. */
    private val open: Glide = Glide { invalidate() }
    /** The all day events of a day, opened out. */
    private val unfold: Glide = Glide { invalidate() }
    private val hours = Scroll().apply { end = 2400f - (FOOT - HEAD - 149f) + 16f }

    override val top get() = when { searching -> TOP; view == View.AGENDA -> TOP + 90f; view == View.MONTH -> GRID + ROWS + LINE; else -> TOP }
    override val drop get() = if (!searching && view == View.MONTH) (1 - open.at) * 5 * ROWS else 0f
    override val across get() = if (!searching && view == View.AGENDA) page.at else 0f
    private val strip get() = TOP - hide.at
    private val wholes get() = of(day).filter { it.whole }
    private val deep get() = 54f + if (view == View.DAY) unfold.at * 54f * (minOf(wholes.size, 4) - 1).coerceAtLeast(0) else 0f
    private val first get() = strip + 90f + deep + 5f
    /** Scrolls to a little before now, or on another day to 8, or to an event from 5 on. */
    private fun start() { val h = if (day == today || view == View.WEEK && today in week..week.plusDays(6)) LocalDateTime.now().hour - 1f else of(day).filter { !it.whole && it.start(day) >= 300 }.minOfOrNull { it.start(day) }?.div(60)?.toFloat()?.coerceAtMost(8f) ?: 8f; hours.to(h * 100f - 10f) }
    init { start() }

    // ---- Drawing

    override fun bar(c: Canvas) { if (searching) super.bar(c) else if (view == View.MONTH || view == View.AGENDA) head(c, if (view == View.MONTH) shown else YearMonth.from(nearer.plusDays(3)), 0f) }
    private val nearer get() = if (page.at > W / 2) week.minusDays(7) else if (page.at < -W / 2) week.plusDays(7) else week
    private fun head(c: Canvas, m: YearMonth, up: Float) {
        c.save(); c.translate(0f, -up); head(c); c.restore()
        big.typeface = Look.regular; big.color = colors.text; big.textAlign = Paint.Align.LEFT
        val s = when (view) { View.DAY -> Words.full(atDay); View.WEEK -> Words.weekOf(Words.first(atDay)); else -> Words.month(m) }
        val n = if (view == View.MONTH) "" else Words.week(if (view == View.AGENDA) nearer.plusDays(3) else atDay)
        c.save(); c.clipRect(0f, BAR - 4f, W, TOP); label.color = colors.second; c.drawText(n, 702f, 92f - up, label)
        val t = Look.short(s, big, 670f - label.measureText(n)); c.drawText(t, 0, t.length, 18f, 94f - up, big); c.restore()
    }
    /** The day in the middle while a swipe is under way. */
    private val atDay get() = day.plusDays(if (page.at > WIDE / 2) -unit else if (page.at < -WIDE / 2) unit else 0)

    override fun over(c: Canvas) {
        if (searching) return
        when (view) { View.DAY, View.WEEK -> schedule(c); View.MONTH -> month(c); View.AGENDA -> weeks(c) }
        if (hours.moving) { hours.step(Below.frame()); tucked(); postInvalidateOnAnimation() }
    }

    private fun schedule(c: Canvas) {
        fill.color = colors.surface; c.drawRect(0f, BAR, W, FOOT, fill)
        val h0 = first; val y0 = h0 - hours.at
        c.save(); c.clipRect(0f, h0, W, FOOT)
        for (k in -1..1) { val x = 90f + k * WIDE + page.at; if (x < W && x + WIDE > 90f) { c.save(); c.clipRect(90f, h0, W, FOOT); c.translate(x, 0f); columns(c, day.plusDays(k * unit), y0); c.restore() } }
        fill.color = colors.surface; c.drawRect(0f, h0, 88f, FOOT, fill); fill.color = colors.bandRule; c.drawRect(88f, h0, 90f, FOOT, fill)
        val now = LocalDateTime.now(); val m = now.hour * 60 + now.minute; val here = if (view == View.DAY) atDay == today else today in Words.first(atDay)..Words.first(atDay).plusDays(6)
        for (h in 0..24) {
            val y = y0 + h * 100f; if (y < h0 - 20 || y > FOOT + 20) continue
            fill.color = colors.rule; c.drawRect(0f, y - 1, 88f, y + 1, fill)
            if (h in 1..23 && !(here && abs(h * 60 - m) < 30)) { hour.color = colors.text; c.drawText(Words.hour(h), 79f, y + 8f, hour) }
        }
        if (here) {
            val y = y0 + m / .6f; fill.color = Look.ACCENT; c.drawRect(90f, y - 1, W, y + 1, fill); arrow.rewind(); arrow.moveTo(90f, y - 9); arrow.lineTo(99f, y); arrow.lineTo(90f, y + 9); arrow.close(); c.drawPath(arrow, fill)
            hour.color = Look.ACCENT; val t = Words.time(now.toLocalTime()).split(" "); if (t.size == 1) c.drawText(t[0], 79f, y + 8f, hour) else { c.drawText(t[0], 79f, y - 3f, hour); c.drawText(t[1], 79f, y + 24f, hour) }
        }
        c.restore()
        // All day events.
        val a = strip + 90f
        fill.color = colors.surface; c.drawRect(0f, a, W, a + deep, fill)
        Look.icon(c, "clock", 44f, a + 27f, 34f, if (colors.bright) 0xFF555555.toInt() else colors.second)
        c.save(); c.clipRect(90f, a, W, a + deep)
        for (k in -1..1) { val x = 90f + k * WIDE + page.at; if (x < W && x + WIDE > 90f) { c.save(); c.translate(x, 0f); wholes(c, day.plusDays(k * unit), a); c.restore() } }
        c.restore()
        fill.color = colors.bandRule; c.drawRect(88f, a, 90f, a + deep, fill); c.drawRect(0f, a + deep, W, a + deep + 5f, fill)
        days(c); head(c, YearMonth.from(day), hide.at)
    }

    private fun columns(c: Canvas, d: LocalDate, y0: Float) {
        val n = if (view == View.DAY) 1 else 7; val w = WIDE / n; val a = if (n == 1) d else Words.first(d)
        for (i in 0 until n) {
            val at = a.plusDays(i.toLong()); val x = i * w; val off = at.dayOfWeek.value > 5; val shade = if (colors.bright) 0xFFF0F0F0.toInt() else 0xFF121212.toInt()
            fill.color = shade; if (off) c.drawRect(x, y0, x + w, y0 + 2400f, fill) else { c.drawRect(x, y0, x + w, y0 + 900f, fill); c.drawRect(x, y0 + 1700f, x + w, y0 + 2400f, fill) }
            if (n == 7 && at == today) { fill.color = Look.fade(Look.ACCENT, .12f); c.drawRect(x, y0, x + w, y0 + 2400f, fill) }
        }
        fill.color = colors.rule; for (h in 0..24) c.drawRect(0f, y0 + h * 100f - 1, WIDE, y0 + h * 100f + 1, fill)
        if (n == 7) { fill.color = colors.rule; for (i in 1..6) c.drawRect(i * w - 1, y0, i * w + 1, y0 + 2400f, fill) }
        for (i in 0 until n) {
            val at = a.plusDays(i.toLong()); val x = i * w
            for ((e, lane, all) in Ev.lanes(of(at), at)) { val r = box(e, lane, all, at, x + if (n == 1) 4f else 2f, w - if (n == 1) 4f else 3f, y0); block(c, e, r, n == 7) }
            fresh?.takeIf { it.toLocalDate() == at }?.let { t ->
                val y = y0 + (t.hour * 60 + t.minute) / .6f; val lit = spot == SLOT; fill.color = Look.fade(if (lit) Look.FOCUS else Look.ACCENT, if (lit) 1f else .3f); c.drawRect(x + 2, y + 1, x + w - 1, y + 99f, fill)
                fill.color = Look.ACCENT; c.drawRect(x + 2, y + 1, x + 10, y + 99f, fill); Look.icon(c, "plus", x + w / 2, y + 50f, 44f, if (lit) Color.WHITE else colors.text)
            }
        }
    }
    /** Where an event stands in its column. In a week, events at the same time partly cover each other. */
    private fun box(e: Ev, lane: Int, all: Int, d: LocalDate, x: Float, w: Float, y0: Float): FloatArray { val step = if (w < 100f && all > 1) min(20f, 40f / (all - 1)) else 0f; val each = if (step > 0f) w - step * (all - 1) else (w - (all - 1) * 4f) / all; val go = if (step > 0f) step else each + 4f; val a = e.start(d); val b = max(e.stop(d), a + Ev.LEAST); return floatArrayOf(x + lane * go, y0 + a / .6f + 1, x + lane * go + each, y0 + b / .6f - 1) }

    private fun block(c: Canvas, e: Ev, r: FloatArray, small: Boolean) {
        if (r[3] < first || r[1] > FOOT) return
        val lit = spot == e.key || e.key == press; val asked = e.answer == Attendees.ATTENDEE_STATUS_INVITED; val no = e.answer == Attendees.ATTENDEE_STATUS_DECLINED
        fill.color = colors.surface; c.drawRect(r[0], r[1], r[2], r[3], fill)
        fill.color = if (lit) Look.FOCUS else Look.fade(e.colour, if (asked || no) .15f else .4f); c.drawRect(r[0], r[1], r[2], r[3], fill)
        val bar = if (small) 6f else 8f; fill.color = if (lit) Color.WHITE else Look.fade(e.colour, if (no) .4f else .85f); c.drawRect(r[0], r[1], r[0] + bar, r[3], fill)
        val w = (r[2] - r[0] - bar - if (small) 6f else 14f).toInt(); val tall = r[3] - r[1]; if (w < 24) return
        val text = if (lit) Color.WHITE else if (no) colors.second else colors.text; val soft = if (lit) 0xD0FFFFFF.toInt() else Look.fade(colors.text, .75f)
        c.save(); c.clipRect(r[0], r[1], r[2] - 2, r[3])
        // The words stay in sight when the start of the event is above the screen.
        val y = max(r[1], minOf(first, r[3] - 50f))
        if (small) { tiny.color = text; val l = wraps.getOrPut("$w/${e.name}/$text") { if (wraps.size > 200) wraps.clear(); StaticLayout.Builder.obtain(e.name, 0, e.name.length, android.text.TextPaint(tiny), w).setIncludePad(false).build() }; c.translate(r[0] + bar + 5f, y + 4f); l.draw(c) }
        else {
            val base = if (tall < 48f) y + tall / 2 + 10f else y + 35f; line.textSize = if (tall < 48f) 28f else 34f; line.color = text; line.isStrikeThruText = no; val t = Look.short(e.name, line, w.toFloat()); c.drawText(t, 0, t.length, r[0] + bar + 7f, base, line)
            if (tall > 74f) { under.color = soft; val s = Look.short(if (e.place.isBlank()) e.times.substringBefore(" (") else e.place.replace('\n', ' '), under, w.toFloat()); c.drawText(s, 0, s.length, r[0] + bar + 7f, y + 68f, under) }
        }
        c.restore()
    }
    private val wraps = HashMap<String, StaticLayout>()

    private fun wholes(c: Canvas, d: LocalDate, y: Float) {
        if (view == View.DAY) {
            val l = of(d).filter { it.whole }; val out = if (d == day) unfold.at else 0f
            if (l.size > 1 && out < 1f) { count.color = Look.fade(colors.text, 1 - out); val t = "+${l.size}"; c.drawText(t, WIDE / 2 - 18f, y + 36f, count); Look.icon(c, "calendar-blank", WIDE / 2 + 26f, y + 27f, 30f, colors.text, 1 - out) }
            if (l.size == 1 || out > 0f) for ((n, e) in l.take(4).withIndex()) { c.saveLayerAlpha(0f, y, WIDE, y + deep, (255 * if (l.size == 1) 1f else out).toInt()); whole(c, e, 4f, y + n * 54f + 2f, WIDE - 2f); c.restore() }
            if (spot == WHOLE) ring(c, 2f, y + 2f, WIDE - 2f, y + deep - 2f)
        } else {
            val a = Words.first(d)
            for (i in 0..6) {
                val at = a.plusDays(i.toLong()); val x = i * 90f; val l = of(at).filter { it.whole }; if (at == today) { fill.color = Look.fade(Look.ACCENT, .12f); c.drawRect(x, y, x + 90f, y + 54f, fill) }
                if (l.size == 1) whole(c, l[0], x + 2f, y + 2f, x + 88f) else if (l.size > 1) { count.color = colors.text; c.drawText("+${l.size}", x + 28f, y + 36f, count); Look.icon(c, "calendar-blank", x + 66f, y + 27f, 26f, colors.text) }
                fill.color = colors.rule; if (i > 0) c.drawRect(x - 1, y, x + 1, y + 54f, fill)
                if (spot == WHOLE && at == day) ring(c, x + 2f, y + 2f, x + 88f, y + 52f)
            }
        }
    }
    private fun ring(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) { fill.style = Paint.Style.STROKE; fill.strokeWidth = 4f; fill.color = Look.ACCENT; c.drawRect(x0, y0, x1, y1, fill); fill.style = Paint.Style.FILL }
    private fun whole(c: Canvas, e: Ev, x0: Float, y: Float, x1: Float) {
        val lit = e.key == press; fill.color = if (lit) Look.FOCUS else Look.fade(e.colour, .4f); c.drawRect(x0, y, x1, y + 50f, fill); fill.color = Look.fade(e.colour, .85f); c.drawRect(x0, y, x0 + 6f, y + 50f, fill)
        val p = if (x1 - x0 < 100) tiny else less; p.color = if (lit) Color.WHITE else colors.text; val t = Look.short(e.name, p, x1 - x0 - 18f); c.save(); c.clipRect(x0, y, x1, y + 50f); c.drawText(t, 0, t.length, x0 + 13f, y + 34f, p); c.restore()
    }

    /** The days of the week over the hours. */
    private fun days(c: Canvas) {
        val y = strip; fill.color = colors.surface; c.drawRect(0f, y, W, y + 90f, fill)
        mark.color = colors.text; c.drawText(atDay.month.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()), 44f, y + 53f, mark)
        val w0 = week; c.save(); c.clipRect(90f, y, W, y + 90f)
        for (k in -1..1) {
            // A swipe by a day takes the strip along only when it leaves the week.
            val w = if (unit == 7L) w0.plusDays(k * 7L) else Words.first(day.plusDays(k * unit)); if (unit == 1L && k != 0 && w == w0) continue
            val stays = unit == 1L && k == 0 && Words.first(day.plusDays(if (page.at > 0) -1 else 1)) == w0
            val x0 = 90f + if (stays) 0f else k * WIDE + page.at; if (x0 >= W || x0 + WIDE <= 90f) continue
            for (i in 0..6) {
                val d = w.plusDays(i.toLong()); val x = x0 + i * 90f; val chosen = d == if (k == 0 && stays) atDay else day.plusDays(k * unit)
                val box = chosen && (view == View.DAY || spot == STRIP); val lit = chosen && spot == STRIP
                if (box) { fill.color = if (lit) Look.FOCUS else if (d == today) Look.ACCENT else if (colors.bright) 0xFF666666.toInt() else 0xFF4A4A4A.toInt(); c.drawRect(x, y + 34f, x + 90f, y + 88f, fill) }
                label2.color = if (d == today) Look.ACCENT else colors.text; c.drawText(Words.day(d), x + 45f, y + 24f, label2)
                date.color = if (box) Color.WHITE else if (d == today) Look.ACCENT else colors.text; c.drawText("${d.dayOfMonth}", x + 48f, y + 73f, date)
                marks(c, d, x + 11f, y + 61f, box)
                if (i > 0) { fill.color = colors.bandRule; c.drawRect(x - 1, y + 44f, x + 1, y + 78f, fill) }
            }
        }
        c.restore()
        fill.color = colors.rule; c.drawRect(90f, y + 32f, W, y + 34f, fill); fill.color = colors.bandRule; c.drawRect(0f, y + 88f, W, y + 90f, fill)
    }
    /** A square for all day events and a dot for the others. */
    private fun marks(c: Canvas, d: LocalDate, x: Float, y: Float, white: Boolean) {
        val l = of(d); val a = l.firstOrNull { it.whole }; val b = l.firstOrNull { !it.whole }; val two = a != null && b != null
        if (a != null) { fill.color = if (white) Color.WHITE else a.colour; val t = y + if (two) -8f else 0f; c.drawRect(x - 6f, t - 6f, x + 6f, t + 6f, fill) }
        if (b != null) { fill.color = if (white) Color.WHITE else b.colour; c.drawCircle(x, y + if (two) 9f else 0f, 6f, fill) }
    }

    // ---- Month

    private val m0 get() = YearMonth.from(day)
    private fun rows(m: YearMonth, by: Long) = ChronoUnit.WEEKS.between(Words.first(m.atDay(1)), Words.first(m.plusMonths(by).atDay(1))) * ROWS
    private val shown get() = if (flow.at > rows(m0, 1) / 2) m0.plusMonths(1) else if (flow.at < rows(m0, -1) / 2) m0.minusMonths(1) else m0
    private val line0 get() = GRID + ROWS * 6 - open.at * 5 * ROWS
    private fun month(c: Canvas) {
        fill.color = colors.surface; c.drawRect(0f, TOP, W, GRID, fill)
        val a = Words.first(m0.atDay(1)); val r0 = ChronoUnit.WEEKS.between(a, week); val y0 = GRID - flow.at - open.at * r0 * ROWS; val end = line0
        c.save(); c.clipRect(0f, GRID, W, end); fill.color = colors.surface; c.drawRect(0f, GRID, W, end, fill)
        val r1 = kotlin.math.floor((GRID - y0) / ROWS).toInt(); val cell = W / 7
        for (r in r1..r1 + 7) for (i in 0..6) {
            val d = a.plusDays(r * 7L + i); val x = i * cell; val y = y0 + r * ROWS; if (y > end) break
            val box = d == day && shown == m0; val out = YearMonth.from(d) != shown
            fill.color = if (box) (if (spot == CELL) Look.FOCUS else if (d == today) Look.ACCENT else if (colors.bright) 0xFF666666.toInt() else 0xFF4A4A4A.toInt()) else if (out) (if (colors.bright) 0xFFF0F0F0.toInt() else 0xFF161616.toInt()) else colors.surface
            c.drawRect(x, y, x + cell, y + ROWS, fill)
            date.color = if (box) Color.WHITE else if (d == today) Look.ACCENT else if (out) colors.second else colors.text; c.drawText("${d.dayOfMonth}", x + cell / 2, y + ROWS / 2 + 12f, date); marks(c, d, x + 14f, y + ROWS / 2, box)
            if (i == 0) { fill.color = colors.rule; c.drawRect(0f, y + ROWS - 2, W, y + ROWS, fill) } else { fill.color = colors.rule; c.drawRect(x, y + ROWS - 2, x + cell, y + ROWS, fill) }
        }
        c.restore()
        for (i in 0..6) { val d = a.plusDays(i.toLong()); label2.color = colors.text; c.drawText(Words.day(d), i * cell + cell / 2, TOP + 24f, label2) }
        fill.color = colors.rule; c.drawRect(0f, GRID - 2, W, GRID, fill)
        // The chosen day, which pulls its events up.
        val lit = spot == STRIP; fill.color = if (lit) Look.FOCUS else colors.surface; c.drawRect(0f, end, W, end + LINE, fill); if (press == "line") { fill.color = 0x1A808080; c.drawRect(0f, end, W, end + LINE, fill) }
        fill.color = colors.bandRule; c.drawRect(0f, end, W, end + 2, fill); c.drawRect(0f, end + LINE - 2, W, end + LINE, fill)
        val d = if (shown == m0) day else shown.atDay(minOf(day.dayOfMonth, shown.lengthOfMonth()))
        less.color = if (lit) Color.WHITE else colors.text; val n = Words.week(d); label.color = if (lit) Color.WHITE else colors.second; c.drawText(n, 640f, end + LINE / 2 + 9f, label); val t = Look.short(Words.full(d), less, 600f - label.measureText(n)); c.drawText(t, 0, t.length, 20f, end + LINE / 2 + 10f, less)
        c.save(); c.rotate(180f * open.at, 681f, end + LINE / 2); fill.color = if (lit) Color.WHITE else colors.text; fill.strokeWidth = 4f; fill.strokeCap = Paint.Cap.ROUND; c.drawLine(667f, end + LINE / 2 + 7f, 681f, end + LINE / 2 - 7f, fill); c.drawLine(681f, end + LINE / 2 - 7f, 695f, end + LINE / 2 + 7f, fill); fill.strokeCap = Paint.Cap.BUTT; c.restore()
    }

    // ---- Agenda

    private fun weeks(c: Canvas) {
        // The weeks beside this one, during a swipe.
        if (page.at != 0f) { val k = if (page.at > 0) -1L else 1L; c.save(); c.clipRect(0f, top, W, foots); c.translate(page.at + k * W, 0f); var y = top; val l = agenda(week.plusDays(k * 7))
            if (l.isEmpty()) { less.color = colors.second; less.textAlign = Paint.Align.CENTER; c.drawText("Your schedule is free.", 360f, (top + foots) / 2, less); less.textAlign = Paint.Align.LEFT }
            for (r in l) { if (y > foots) break; r.draw(c, this, y, false); fill.color = colors.rule; if (r.lights) c.drawRect(0f, y + r.tall - 2, W, y + r.tall, fill); y += r.tall }; c.restore() }
        fill.color = colors.surface; c.drawRect(0f, TOP, W, TOP + 88f, fill); fill.color = colors.bandRule; c.drawRect(0f, TOP + 88f, W, TOP + 90f, fill)
        val m = YearMonth.from(nearer.plusDays(3)); val a = Words.first(m.atDay(1))
        for (n in 0..5) {
            val w = a.plusDays(n * 7L); val z = w.plusDays(6); val x = n * 120f; val on = w == nearer; val now = today in w..z
            if (on) { fill.color = if (spot == STRIP) Look.FOCUS else if (now) Look.ACCENT else if (colors.bright) 0xFF666666.toInt() else 0xFF4A4A4A.toInt(); c.drawRect(x, TOP, x + 120f, TOP + 88f, fill) }
            for ((i, d) in listOf(w, z).withIndex()) { val p = if (d >= today) heavy else thin; p.color = if (on) Color.WHITE else if (d < today || YearMonth.from(d) != m) colors.second else colors.text; c.drawText(Words.short(d), x + 60f, TOP + 37f + i * 31f, p) }
        }
    }

    // ---- Touch

    private var x0 = 0f; private var y0 = 0f; private var last = 0f; private var base = 0f
    /** What the finger does: 1 sideways, 2 hours, 3 month, 4 day panel, 5 menu, 6 nothing more. 0 is not known yet, -1 is a list's own touch. */
    private var way = 0
    private var press: String? = null; private val speed = VelocityTracker.obtain()
    private var target: Any? = null
    private val hold = Runnable { val e = target as? Ev ?: return@Runnable; way = 5; press = null; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); pages.menu.hold(held(e), acts()); invalidate() }
    private var listed = false

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.rawX; val y = e.rawY
        if (e.actionMasked == MotionEvent.ACTION_DOWN && (searching || panelX > 0f || y > 690f)) { way = -1; listed = false }
        if (way == -1 && !listed) { super.onTouchEvent(e); if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) way = 0; return true }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(MotionEvent.obtain(e).apply { offsetLocation(x - e.x, y - e.y) })
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = x; y0 = y; last = y; way = 0; press = null; target = null; foot.light(-1); at = On.NONE
                listed = !own && y > top
                if (listed) { way = -1; super.onTouchEvent(e) }
                spot = null
                if (page.moving) { way = 1; page.stop(); base = page.at } else if (flow.moving) { way = 3; flow.stop(); base = flow.at } else if (open.moving) { way = 4; open.stop(); base = open.at } else if (hours.moving) { way = 2 }
                hours.grab()
                if (way == 0) { target = hit(x, y); press = when (val t = target) { is Ev -> t.key; "line" -> "line"; else -> null }; if (target is Ev) postDelayed(hold, 500) }
                if (way > 0 && listed) { super.onTouchEvent(MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }); listed = false }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = x - x0; val dy = y - y0
                if (way <= 0 && !(listed && pages.menu.up)) {
                    val side = abs(dx) > SLOP && abs(dx) > abs(dy); val up = abs(dy) > SLOP && abs(dy) > abs(dx); val was = way
                    if (way == -1 && !listed) return true
                    if (side && view != View.MONTH) { way = 1; unit = if (view == View.DAY && y0 > strip + 90f) 1 else 7; base = 0f; x0 = x }
                    else if (side && !listed) way = 6
                    else if (up && view == View.MONTH && (if (listed) dy > 0 && scroll.at <= 0f else y0 >= line0 || open.to > 0f)) { way = 4; base = open.at; y0 = y }
                    else if (up && !listed) { way = when { view == View.MONTH -> 3; view == View.AGENDA -> 6; else -> 2 }; y0 = y; last = y; base = 0f }
                    if (way != was) { removeCallbacks(hold); press = null; if (listed && way > 0) { listed = false; super.onTouchEvent(MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL }) } }
                }
                when (way) {
                    -1 -> super.onTouchEvent(e)
                    1 -> page.set((base + x - x0).coerceIn(-span, span))
                    2 -> { hoursBy(y - last); last = y }
                    3 -> flow.set((base + y0 - y).coerceIn(rows(m0, -1), rows(m0, 1)))
                    4 -> open.set((base + (y0 - y) / (5 * ROWS)).coerceIn(0f, 1f))
                    5 -> pages.menu.finger(x, y)
                }
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold); speed.computeCurrentVelocity(1000); val vx = speed.xVelocity; val vy = speed.yVelocity; val up = e.actionMasked == MotionEvent.ACTION_UP; press = null
                when (way) {
                    -1 -> super.onTouchEvent(e)
                    0 -> if (up) tapped(x, y)
                    1 -> aside(if (up && (vx > 400 || vx > -400 && page.at > .42f * span)) -1 else if (up && (vx < -400 || vx < 400 && page.at < -.42f * span)) 1 else 0)
                    2 -> { hours.release(-vy, System.nanoTime()); if (hide.at > 0f && hide.at < 80f) hide.go(if (hide.at > 40f) 80f else 0f, 150f) }
                    3 -> months(if (vy < -400 || vy < 400 && flow.at > rows(m0, 1) * .42f) 1 else if (vy > 400 || vy > -400 && flow.at < rows(m0, -1) * .42f) -1 else 0)
                    4 -> pull(vy < -400 || vy < 400 && open.at > .5f)
                    5 -> pages.menu.let()
                }
                way = 0; listed = false; target = null; invalidate()
            }
        }
        return true
    }
    private val span get() = if (view == View.AGENDA) W else WIDE
    /** The title goes up before the hours scroll and comes down after them. */
    private fun hoursBy(dy: Float) {
        if (dy < 0) { val a = minOf(80f - hide.at, -dy); if (a > 0) hide.set(hide.at + a); if (-dy - a > 0) hours.drag(dy + a) }
        else if (hours.at > 0f || hide.at <= 0f) hours.drag(dy) else hide.set(max(0f, hide.at - dy))
    }
    private fun tucked() { if (!hours.moving && hours.at <= 0f && hide.to > 0f) hide.go(0f, 150f) }
    private fun aside(n: Int) {
        val to = -n * span; if (n != 0) fresh = null
        page.go(to, Glide.ms(to - page.at)) { if (n != 0) { day = day.plusDays(n * unit); if (view != View.DAY && today in week..week.plusDays(6)) day = today; unfold.set(0f); need(); scroll.to(0f) }; page.set(0f); keeps(); list(); invalidate() }
    }
    private fun months(n: Int) { val to = if (n == 0) 0f else rows(m0, n.toLong()); flow.go(to, Glide.ms(to - flow.at)) { if (n != 0) { val m = m0.plusMonths(n.toLong()); day = if (m == YearMonth.from(today)) today else m.atDay(minOf(day.dayOfMonth, m.lengthOfMonth())); need() }; flow.set(0f); list(); invalidate() } }
    private fun pull(up: Boolean) { val to = if (up) 1f else 0f; if (up) list() else { light(null); scroll.to(0f) }; open.go(to, Glide.ms((to - open.at) * 5 * ROWS)) { invalidate() } }

    /** What is at a point: an event, a time, or the name of something else. */
    private fun hit(x: Float, y: Float): Any? = when (view) {
        View.MONTH -> if (y in GRID..line0) a0(x, y) else if (y > line0 && y < line0 + LINE) "line" else null
        View.AGENDA -> if (y in TOP..TOP + 88f) Words.first(YearMonth.from(nearer.plusDays(3)).atDay(1)).plusDays((x / 120f).toInt().coerceIn(0, 5) * 7L) else null
        else -> if (y < strip || y > FOOT) null else if (y < strip + 90f) (if (x > 90f) week.plusDays(((x - 90f) / 90f).toLong().coerceIn(0, 6)) else null)
        else if (y < first) { val d = column(x); val l = of(d).filter { it.whole }; if (x < 90f || l.isEmpty()) null else if (l.size == 1) l[0] else if (view == View.DAY && unfold.to > 0f) l.getOrNull(((y - strip - 90f) / 54f).toInt()) else "whole" }
        else if (x < 90f) null else {
            val d = column(x); val n = if (view == View.DAY) 1 else 7; val w = WIDE / n; val cx = 90f + if (n == 1) 0f else ChronoUnit.DAYS.between(week, d) * w
            Ev.lanes(of(d), d).asReversed().firstOrNull { (e, lane, all) -> val r = box(e, lane, all, d, cx, w, first - hours.at); x >= r[0] && x < r[2] && y >= r[1] && y < r[3] }?.first
                ?: (((y - first + hours.at) * .6f / 30).toInt().coerceIn(0, 47)).let { d.atTime(it / 2, it % 2 * 30) }
        }
    }
    private fun a0(x: Float, y: Float): LocalDate { val a = Words.first(m0.atDay(1)); val r0 = ChronoUnit.WEEKS.between(a, week); return a.plusDays(((y - GRID + open.at * r0 * ROWS) / ROWS).toLong() * 7 + (x / (W / 7)).toLong().coerceIn(0, 6)) }
    private fun column(x: Float) = if (view == View.DAY) day else week.plusDays(((x - 90f) / 90f).toLong().coerceIn(0, 6))

    /** The place for a new event that a tap on free time opens. A second tap adds it. */
    private var fresh: LocalDateTime? = null
    private fun tapped(x: Float, y: Float) {
        val was = fresh; fresh = null
        when (val t = hit(x, y)) {
            is Ev -> open(t)
            is LocalDateTime -> if (was != null && was.toLocalDate() == t.toLocalDate() && !t.isBefore(was) && t < was.plusHours(1)) add(was) else { fresh = t.withMinute(t.minute / 30 * 30); day = t.toLocalDate() }
            is LocalDate -> when (view) {
                View.MONTH -> { choose(t); pull(true) }
                View.AGENDA -> { val n = ChronoUnit.WEEKS.between(week, t); if (n != 0L) go(if (today in t..t.plusDays(6)) today else t) }
                View.WEEK -> { day = t; look(View.DAY) }
                else -> if (t != day) { day = t; unfold.set(0f); need(); invalidate() }
            }
            "line" -> pull(open.to == 0f)
            "whole" -> if (view == View.WEEK) { day = column(x); look(View.DAY); unfold.go(1f, 200f) } else unfold.go(1f, 200f)
            else -> if (view == View.DAY && unfold.to > 0f) unfold.go(0f, 200f)
        }
        invalidate()
    }
    private fun choose(d: LocalDate) { val m = YearMonth.from(d); day = d; need(); if (m != m0) flow.set(0f); list() }

    // ---- Trackpad and keys

    /** What has trackpad focus in the day, week and month views: an event's key or one of the names below. */
    private var spot: String? = null
    private var clicked = false

    override fun toHead() { if (searching) super.toHead() else if (view == View.AGENDA || view == View.MONTH) { at = On.NONE; spot = STRIP; invalidate() } else spot = items(day).lastOrNull { visible(it) } ?: STRIP }
    /** The events of a day and its free hours, from top to bottom. */
    private fun items(d: LocalDate): List<String> { val l = of(d).filter { !it.whole && it.on(d) }; return (if (of(d).any { it.whole }) listOf(WHOLE) else emptyList()) + (0..23).flatMap { h -> val own = l.filter { it.start(d) / 60 == h }.sortedBy { it.start(d) }; if (own.isNotEmpty()) own.map { it.key } else if (l.any { it.start(d) < h * 60 + 60 && it.stop(d) > h * 60 }) emptyList() else listOf("$h") } }
    private fun topOf(s: String): Float = if (s == WHOLE) 0f else if ('/' in s) of(day).first { it.key == s }.start(day) / .6f else (s.toIntOrNull() ?: 0) * 100f
    private fun visible(s: String) = topOf(s).let { it >= hours.at - 1 && it + 50f < hours.at + FOOT - first }
    private fun stand(s: String?) {
        fresh = null; val h = s?.toIntOrNull(); spot = if (h != null) { fresh = day.atTime(h, 0); SLOT } else s
        if (s == null || s == WHOLE || s == STRIP) return
        val y = topOf(s); val view = FOOT - first
        if (y < hours.at) { hours.glide(y - 20f); if (y < 200f) hide.go(0f, 150f) } else if (y + 110f > hours.at + view) { if (hide.to < 80f) hide.go(80f, 150f); hours.glide(y + 120f - view) }
    }
    private val here get() = if (spot == SLOT) fresh?.hour?.toString() else spot
    private val litEv get() = spot?.takeIf { '/' in it }?.let { k -> of(day).firstOrNull { it.key == k } }

    override fun litActs(): Held? = if (own) litEv?.let(::held) else super.litActs()

    override fun key(code: Int, e: KeyEvent): Boolean {
        if (searching || panelOut || at == On.FOOT) return super.key(code, e)
        val up = code == KeyEvent.KEYCODE_DPAD_UP; val down = code == KeyEvent.KEYCODE_DPAD_DOWN; val left = code == KeyEvent.KEYCODE_DPAD_LEFT; val right = code == KeyEvent.KEYCODE_DPAD_RIGHT; val click = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER
        if (click && (own || spot == STRIP)) { if (e.repeatCount == 0) clicked = spot != null else if (clicked) { clicked = false; litEv?.let { pages.menu.open(held(it), acts()) } }; return true }
        if (!(up || down || left || right)) return if (click) super.key(code, e) else letter(code, e)
        if (!own) {
            if (spot == STRIP) { if (down) { spot = null; if (view == View.MONTH || rows.any { it.lights }) super.key(code, e) else toFoot() } else if (up) { if (view == View.MONTH) pull(false) } else if (view == View.AGENDA) step(if (left) -1 else 1) else { choose(day.plusDays(if (left) -1 else 1)) }; invalidate(); return true }
            if (left || right) { if (view == View.AGENDA) step(if (left) -1 else 1) else choose(day.plusDays(if (left) -1 else 1)); return true }
            return super.key(code, e)
        }
        if (view == View.MONTH) {
            when {
                spot == STRIP -> if (up) spot = CELL else if (down) { spot = null; toFoot() }
                spot == null -> spot = CELL
                down && ChronoUnit.WEEKS.between(Words.first(m0.atDay(1)), week) >= 5 || down && YearMonth.from(day.plusDays(7)) != m0 -> spot = STRIP
                else -> { val to = day.plusDays(if (up) -7 else if (down) 7 else if (left) -1 else 1); choose(to) }
            }
            invalidate(); return true
        }
        val l = items(day); val n = l.indexOf(here)
        when {
            spot == null -> { stand(l.firstOrNull { visible(it) && it != WHOLE } ?: l.last()) }
            spot == STRIP -> if (left || right) step(if (left) -1 else 1) else if (down) stand(l.firstOrNull { it == WHOLE || visible(it) } ?: l.first())
            up -> if (n <= 0) { stand(STRIP); hide.go(0f, 150f); hours.glide(0f) } else stand(l[n - 1])
            down -> if (n >= l.size - 1) { stand(null); toFoot() } else if (n >= 0) stand(l[n + 1])
            else -> {
                // Events side by side, then the next day.
                val lanes = Ev.lanes(of(day), day); val me = lanes.firstOrNull { it.first.key == spot }; val by = if (left) -1 else 1
                val next = me?.let { m -> lanes.firstOrNull { it.second == m.second + by && it.first.begin < m.first.end && it.first.end > m.first.begin } }
                if (next != null) stand(next.first.key) else { keep = here?.let { if (it == WHOLE) 0 else (topOf(it) / 100f).toInt() }; step(by); if (!page.moving) keeps() else { spot = null; fresh = null } }
            }
        }
        invalidate(); return true
    }
    /** The hour that trackpad focus returns to on the next day. */
    private var keep: Int? = null
    private fun keeps() { val h = keep ?: return; keep = null; val l = items(day); stand(l.firstOrNull { it != WHOLE && topOf(it) >= h * 100f } ?: l.last()) }
    /** To the day, week or month before or after. In the week view the trackpad goes by days. */
    private fun step(n: Int) {
        if (view == View.WEEK) { val w = week; val to = day.plusDays(n.toLong()); if (Words.first(to) == w) { day = to; need(); return } }
        unit = if (view == View.DAY) 1 else 7; val w = span; if (page.moving) page.stop()
        if (view == View.WEEK) { val to = day.plusDays(n.toLong()); page.go(-n * w, Glide.ms(w)) { day = to; page.set(0f); need(); keeps(); invalidate() } } else aside(n)
    }
    override fun keyUp(code: Int, e: KeyEvent): Boolean {
        if (searching || at == On.FOOT || !own && spot != STRIP) return super.keyUp(code, e)
        if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER || !clicked) return false
        clicked = false
        when (spot) {
            STRIP -> if (view == View.MONTH) pull(open.to == 0f) else if (view == View.WEEK) look(View.DAY)
            CELL -> { spot = STRIP; pull(true) }
            WHOLE -> of(day).filter { it.whole }.let { l -> if (l.size == 1) open(l[0]) else pages.menu.open(Held(Words.full(day), "", l.map { x -> Act(x.name, "calendar-blank") { open(x) } }), emptyList()) }
            SLOT -> fresh?.let { add(it) }
            else -> litEv?.let(::open)
        }
        invalidate(); return true
    }

    override fun letter(code: Int, e: KeyEvent): Boolean {
        if (e.repeatCount > 0) return false
        when (code) {
            KeyEvent.KEYCODE_M -> look(View.MONTH); KeyEvent.KEYCODE_W -> look(View.WEEK); KeyEvent.KEYCODE_D -> look(View.DAY); KeyEvent.KEYCODE_A -> look(View.AGENDA)
            KeyEvent.KEYCODE_T -> go(today); KeyEvent.KEYCODE_C -> add(fresh); KeyEvent.KEYCODE_G -> dated(); KeyEvent.KEYCODE_S -> post { search(true) }
            KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_P -> { val n = if (code == KeyEvent.KEYCODE_N) 1 else -1; if (view == View.MONTH) { if (open.to > 0f) choose(day.plusDays(n.toLong())) else months(n) } else { unit = if (view == View.DAY) 1 else 7; if (page.moving) { page.stop(); page.set(0f) }; spot = null; aside(n) } }
            KeyEvent.KEYCODE_SPACE -> if (own && view != View.MONTH) { val by = FOOT - first - 50f; hide.go(if (e.isShiftPressed && hours.at <= by) 0f else 80f, 150f); hours.glide(hours.at + if (e.isShiftPressed) -by else by); spot = null; fresh = null } else if (own) months(if (e.isShiftPressed) -1 else 1) else return super.letter(code, e)
            KeyEvent.KEYCODE_E -> (litEv ?: return super.letter(code, e)).let { if (it.writes) deeds.edit(it.id, it.begin, it.end, it.repeats) }
            KeyEvent.KEYCODE_DEL -> (litEv ?: return super.letter(code, e)).let { if (it.writes) deeds.delete(it.id, it.begin, it.repeats, it.name) }
            else -> return super.letter(code, e)
        }
        invalidate(); return true
    }

    override fun back(): Boolean {
        if (super.back()) return true
        if (fresh != null && spot == null) { fresh = null; invalidate(); return true }
        if (view == View.MONTH && open.to > 0f) { spot = null; pull(false); return true }
        if (unfold.to > 0f) { unfold.go(0f, 200f); return true }
        return false
    }
    override fun restyle() { super.restyle(); wraps.clear() }

    private companion object {
        const val HEAD = BAR; const val WIDE = 630f; const val GRID = TOP + 34f; const val ROWS = 65f; const val LINE = 80f
        const val STRIP = "strip"; const val CELL = "cell"; const val SLOT = "slot"; const val WHOLE = "whole"
        val label = Look.text(24f, Look.regular, 0, Paint.Align.RIGHT); val label2 = Look.text(23f, Look.semibold, 0, Paint.Align.CENTER); val mark = Look.text(24f, Look.semibold, 0, Paint.Align.CENTER)
        val date = Look.text(33f, Look.bold, 0, Paint.Align.CENTER); val hour = Look.text(23f, Look.semibold, 0, Paint.Align.RIGHT); val arrow = Path()
        val line = Look.text(34f, Look.regular, 0); val under = Look.text(28f, Look.light, 0); val tiny = Look.text(23f, Look.regular, 0); val less = Look.text(28f, Look.regular, 0); val count = Look.text(24f, Look.semibold, 0, Paint.Align.CENTER)
        val heavy = Look.text(23f, Look.semibold, 0, Paint.Align.CENTER); val thin = Look.text(23f, Look.regular, 0, Paint.Align.CENTER)
        val began = Look.words(25f, Look.bold, 0, Paint.Align.RIGHT); val ended = Look.words(25f, Look.light, 0, Paint.Align.RIGHT)
        /** Small pages for the side panel: a month, a week, a day and a list. */
        val GLYPHS: List<Bitmap> = (0..3).map { n ->
            Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888).also { b ->
                val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; strokeWidth = 5f }
                if (n == 3) { for (i in 0..2) { c.drawCircle(18f, 30f + i * 30f, 6f, p); c.drawRect(34f, 26f + i * 30f, 108f, 34f + i * 30f, p) }; return@also }
                p.style = Paint.Style.STROKE; c.drawRoundRect(12f, 14f, 108f, 106f, 6f, 6f, p); p.style = Paint.Style.FILL; c.drawRect(12f, 14f, 108f, 34f, p)
                when (n) { 0 -> for (r in 0..2) for (i in 0..3) c.drawRect(26f + i * 19f, 46f + r * 19f, 37f + i * 19f, 57f + r * 19f, p); 1 -> for (i in 0..3) c.drawRect(26f + i * 19f, 63f, 37f + i * 19f, 76f, p); else -> c.drawRect(68f, 64f, 88f, 84f, p) }
            }
        }
    }
}

/** The calendars of all accounts, each shown or not. */
class CalsPage(context: Context) : ListPage(context) {
    override val name = "Calendars"
    override val searches get() = false
    override val empty get() = if (read) "No Calendars" else ""
    private var read = false
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() } } }
    override fun came() = load()
    private fun load() = Desk.work.execute { val l = try { Diary.cals(context) } catch (e: Exception) { emptyList() }; post { read = true; show(l.groupBy { if (it.local) "On This Phone" else it.account }.flatMap { (a, c) -> listOf<Row>(Band(a)) + c.map { CalRow(it) } }) } }
    private inner class CalRow(private val cal: Cal) : Row("cal${cal.id}", (88f * Type.k).roundToInt().toFloat()) {
        override val name get() = if (cal.name == cal.account) "My Calendar" else cal.name
        override fun open() = Desk.work.execute { try { Diary.show(context, cal, !cal.shown) } catch (e: Exception) { Log.w("tenshell", "calendar", e) }; post { load() } }
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val m = y + tall / 2 - 1; val p = l.paint; p.color = if (colors.bright) 0xFFCCCCCC.toInt() else 0xFF505050.toInt(); c.drawRoundRect(17f, m - 22f, 61f, m + 22f, 4f, 4f, p); p.color = if (cal.shown) cal.colour else if (colors.bright) Color.WHITE else 0xFF1E1E1E.toInt(); c.drawRoundRect(19f, m - 20f, 59f, m + 20f, 3f, 3f, p)
            if (cal.shown) Look.icon(c, "check-bold", 39f, m, 32f, Color.WHITE)
            Type.name.typeface = Look.regular; Type.name.color = if (lit) Color.WHITE else colors.text; val t = Look.short(name, Type.name, 600f); c.drawText(t, 0, t.length, 84f, m + 12f * Type.k, Type.name)
        }
    }
}
