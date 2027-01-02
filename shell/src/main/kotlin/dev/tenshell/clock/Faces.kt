package dev.tenshell.clock

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.format.DateFormat
import android.view.KeyEvent
import dev.tenshell.kit.Act
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.Gap
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.WheelBox
import dev.tenshell.kit.Wheels
import dev.tenshell.ui.Look
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
private const val AM = 0xFFFB3232.toInt(); private const val PM = 0xFF008DC5.toInt()
private const val MID = 282f

/** Follows a finger around a dial and gives the turn since the last call in degrees. */
private class Turn(private val mid: Float) { private var last = 0f
    private fun at(x: Float, y: Float) = (atan2(x - 360f, mid - y) * 180 / PI).toFloat()
    fun grab(x: Float, y: Float) { last = at(x, y) }
    fun by(x: Float, y: Float): Float { val a = at(x, y); val d = ((a - last + 540f).mod(360f)) - 180f; last = a; return d }
}

/** The analog clock with the alarms on its ring. Dragging one sets it: a turn is twelve hours. */
class AlarmFace(page: ClockPage) : Face(page, "Alarm Clock", "alarm") {
    override val top = 514f
    private var all = listOf<Alarm>()
    private var held: Alarm? = null; private var at = 0f; private val turn = Turn(MID)
    /** The alarm last touched, which is shown below the clock. */
    private var chosen = 0L
    private val big = Look.text(44f, Look.light, 0, Paint.Align.CENTER)
    override fun rows(): List<Row> {
        all = Alarms.all(context)
        val a = all.firstOrNull { it.id == chosen } ?: all.filter { it.later > 0 }.minByOrNull { it.later } ?: all.filter { it.next > 0 }.minByOrNull { it.next } ?: all.firstOrNull()
        return listOfNotNull(a?.let { AlarmRow(page, it, 110f, false) { chosen = it.id } })
    }
    override fun foot(f: Foot) { f.main = Act("Add Alarm", "plus") { add() }; f.right = Act("Alarm List", "list-bullets") { page.pages.push(AlarmsPage(context)) } }
    private fun add() = page.pages.push(AlarmPage(context, Alarm(0, AskActivity.soon())))
    override fun acts() = listOf(Act("Add Alarm", "plus", "C") { add() }, Act("Alarm List", "list-bullets", "L") { page.pages.push(AlarmsPage(context)) })

    override fun draw(c: Canvas) {
        val h = held
        Dial.draw(c, Dial.NORMAL, MID, if (h == null) Dial.half(context) else "")
        for (a in all) if (a.lit && a.id != h?.id) { fill.color = if (a.at < 720) AM else PM; Dial.at(210f, a.at % 720 / 2f, MID) { x, y -> c.drawCircle(x, y, 6f, fill) } }
        if (all.isNotEmpty()) { fill.color = 0xFF2B2B2B.toInt(); c.drawRect(0f, 512f, 720f, 514f, fill) }
    }
    /** The held alarm as a pin, with its time in the clock. */
    override fun over(c: Canvas) {
        if (held == null) return; val m = at.roundToInt().mod(1440)
        fill.color = if (m < 720) AM else PM
        Dial.at(210f, m % 720 / 2f, MID) { x, y -> c.save(); c.translate(x, y); c.rotate(m % 720 / 2f); c.drawCircle(0f, -42.5f, 25.5f, fill); c.save(); c.rotate(45f, 0f, -34f); c.drawRect(-17f, -51f, 17f, -17f, fill); c.restore(); c.restore() }
        big.color = fill.color; c.drawText(Dial.time(context, m), 360f, MID - 77f, big)
    }
    override fun grab(x: Float, y: Float): Boolean {
        var near = 44f; var got: Alarm? = null
        for (a in all) if (a.lit) Dial.at(210f, a.at % 720 / 2f, MID) { ax, ay -> val d = hypot(ax - x, ay - y); if (d < near) { near = d; got = a } }
        held = got ?: return false; at = got!!.at.toFloat(); turn.grab(x, y); return true
    }
    override fun drag(x: Float, y: Float) { at += turn.by(x, y) * 2f }
    override fun let(kept: Boolean) {
        val h = held ?: return; held = null; val m = at.roundToInt().mod(1440); chosen = h.id
        if (kept && m != h.at) page.pages.toast.say(Alarms.until(Alarms.save(context, h.copy(at = m, on = true, later = 0)).next)) else page.load()
    }
}

/** The map with night and day, and the time in each city. */
class WorldFace(page: ClockPage) : Face(page, "World Clock", "globe") {
    override val top = 362f
    private val map: Bitmap by lazy { context.assets.open("world.png").use { BitmapFactory.decodeStream(it)!! } }
    private val night = Bitmap.createBitmap(180, 80, Bitmap.Config.ARGB_8888); private var at = 0L
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    override fun rows(): List<Row> = listOf(CityRow(home(), true)) + City.kept(context).map { CityRow(it, false) }
    private fun home() = ZoneId.systemDefault().id.let { z -> City.all(context).firstOrNull { it.zone == z && it.name == z.substringAfterLast('/').replace('_', ' ') } ?: City.all(context).firstOrNull { it.zone == z } ?: City(z.substringAfterLast('/').replace('_', ' '), "", z) }
    override fun foot(f: Foot) { f.main = Act("Add City", "plus") { add() } }
    private fun add() = page.pages.push(CitiesPage(context))
    override fun acts() = listOf(Act("Add City", "plus", "C") { add() }, Act("Select More", "list-checks", on = City.kept(context).isNotEmpty()) { page.selectMore(null) })
    fun picked(keys: Set<String>) = listOf(Act("Remove", "trash", "Del", on = keys.isNotEmpty()) { City.keep(context, City.kept(context).filter { "city${it.name}${it.zone}" !in keys }) })
    override fun wait() = 60_000 - System.currentTimeMillis() % 60_000

    /** Darkens the half of the world that the sun doesn't reach. */
    private fun shade(now: Long) {
        val t = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC); val down = -23.44 * cos(2 * PI / 365 * (t.dayOfYear + 10)) * PI / 180; val noon = (12 - t.hour - t.minute / 60.0) * 15
        val px = IntArray(180 * 80)
        for (x in 0 until 180) { val h = ((x + .5) * 2 - 180 - noon) * PI / 180; for (y in 0 until 80) { val lat = (90 - (y + .5) / 80 * 161) * PI / 180
            val up = asin(sin(lat) * sin(down) + cos(lat) * cos(down) * cos(h)) * 180 / PI; px[y * 180 + x] = ((-up / 6).coerceIn(0.0, 1.0) * .5 * 255).toInt() shl 24 } }
        night.setPixels(px, 0, 180, 0, 0, 180, 80); at = now / 60_000
    }
    override fun draw(c: Canvas) {
        val now = System.currentTimeMillis(); if (at != now / 60_000) shade(now)
        val r = RectF(0f, 40f, 720f, 362f); c.drawBitmap(map, null, r, smooth); c.drawBitmap(night, null, r, smooth)
    }

    private inner class CityRow(private val city: City, private val here: Boolean) : Row("city${city.name}${city.zone}" + if (here) "here" else "", 91f) {
        override val name get() = city.name
        override val about get() = city.country
        override val ticks get() = !here
        private fun move(by: Int) { val l = City.kept(context).toMutableList(); val n = l.indexOf(city); if (n + by in l.indices) { l.removeAt(n); l.add(n + by, city); City.keep(context, l) } }
        override fun acts(): List<Act> { if (here) return emptyList(); val l = City.kept(context); val n = l.indexOf(city)
            return listOf(Act("Move Up", "arrow-up", on = n > 0) { move(-1) }, Act("Move Down", "arrow-down", on = n < l.size - 1) { move(1) }, Act("Select More", "list-checks") { page.selectMore(key) }, Act("Remove", "trash", "Del", last = true) { City.keep(context, l - city) }) }
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val t = city.time(); val ink = if (lit) Color.WHITE else l.colors.text; val m = t.hour * 60 + t.minute; val s = Dial.time(context, m).split(' ')
            half.color = ink; huge.color = ink; val w = if (s.size > 1) half.measureText(s[1]) + 6f else 0f
            if (s.size > 1) c.drawText(s[1], 700f, y + 62f, half); c.drawText(s[0], 700f - w, y + 62f, huge)
            big.color = ink; Look.short(city.name, big, 660f - w - huge.measureText(s[0])).let { c.drawText(it, 0, it.length, 20f, y + 42f, big) }
            small.color = if (lit) 0xD0FFFFFF.toInt() else l.colors.second; c.drawText(if (here) "Local time" else Say.apart(t.toLocalDate().toEpochDay() - java.time.LocalDate.now().toEpochDay(), t.offset.totalSeconds - ZoneId.systemDefault().rules.getOffset(Instant.now()).totalSeconds), 20f, y + 74f, small)
        }
    }
    companion object {
        private val big = Look.text(33f, Look.regular, 0); private val small = Look.text(24f, Look.regular, 0); private val huge = Look.text(55f, Look.light, 0, Paint.Align.RIGHT); private val half = Look.text(25f, Look.regular, 0, Paint.Align.RIGHT)
    }
}

/** Cities to add to the world clock. Typing searches. */
class CitiesPage(context: android.content.Context) : ListPage(context) {
    override val name = "Add City"
    override val hint = "City or country"
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; main = Act("Search", "magnifying-glass") { search(true) } } }
    override fun came() { if (rows.isEmpty()) { searched(""); post { if (onTop && !searching) search(true) } } }
    override fun searched(words: String) { val w = words.lowercase(); val all = City.all(context)
        show((if (w.isEmpty()) all else all.filter { it.name.lowercase().startsWith(w) } + all.filter { !it.name.lowercase().startsWith(w) && (" $w" in " " + it.name.lowercase() || " $w" in " " + it.country.lowercase()) }).map { CityRow(it) }) }
    private inner class CityRow(private val city: City) : Row("${city.name}|${city.country}", 88f) {
        override val name get() = city.name
        override fun open() { val l = City.kept(context); if (city !in l) City.keep(context, l + city); pages.pop() }
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            big.color = if (lit) Color.WHITE else l.colors.text; c.drawText(city.name, 18f, y + 40f, big); small.color = if (lit) 0xD0FFFFFF.toInt() else l.colors.second; c.drawText(city.country, 18f, y + 74f, small)
            time.color = small.color; c.drawText(Dial.time(context, city.time().let { it.hour * 60 + it.minute }), 700f, y + 54f, time)
        }
    }
    private companion object { val big = Look.text(33f, Look.regular, 0); val small = Look.text(24f, Look.regular, 0); val time = Look.text(28f, Look.regular, 0, Paint.Align.RIGHT) }
}

/** The stopwatch with a digital display and its laps. */
class WatchFace(page: ClockPage) : Face(page, "Stopwatch", "timer") {
    private val some get() = Stopwatch.laps(context).isNotEmpty()
    override val top get() = if (some) 312f else 260f
    private val head = Look.text(30f, Look.bold, 0xFFD3D3D3.toInt())
    private val lap = Look.text(37f, Look.light, Color.WHITE)
    override fun rows(): List<Row> { val n = Stopwatch.laps(context).size; return if (n == 0) emptyList() else (n downTo 0).map { Lap(it) } }
    private fun turn() { Stopwatch.turn(context); page.click() }
    private fun lap() { if (Stopwatch.runs(context)) { Stopwatch.lap(context); page.click() } }
    private fun reset() { if (!Stopwatch.runs(context)) Stopwatch.reset(context) }
    private fun second() = if (Stopwatch.runs(context)) Act("Lap", "flag", "L") { lap() } else Act("Reset", "arrow-counter-clockwise", "R", on = Stopwatch.at(context) > 0) { reset() }
    private fun main() = Stopwatch.runs(context).let { Act(if (it) "Stop" else "Start", if (it) "pause-fill" else "play-fill", "S") { turn() } }
    override fun foot(f: Foot) { f.main = main(); f.right = second() }
    override fun acts() = listOf(main(), second())
    override fun letter(code: Int): Boolean { when (code) { KeyEvent.KEYCODE_SPACE -> turn(); else -> return false }; return true }
    override fun wait() = if (Stopwatch.runs(context)) 33L else 60_000L

    override fun draw(c: Canvas) {
        val ms = Stopwatch.at(context); val s = ms / 1000; val y = if (some) 75f else 84f
        val t = intArrayOf((s / 3600 % 10).toInt(), (s / 600 % 6).toInt(), (s / 60 % 10).toInt(), (s / 10 % 6).toInt(), (s % 10).toInt(), (ms / 100 % 10).toInt())
        for ((n, x) in PLACES.withIndex()) digit(c, 20.5f + x, y, t[n])
        fill.color = Color.WHITE
        for (x in floatArrayOf(99f, 321f)) { mark(c, 20.5f + x + 9f, y + 42f); mark(c, 20.5f + x, y + 90f) }; mark(c, 20.5f + 539f, y + 131f)
        if (some) { c.drawText("Lap", 20f, 292f, head); val w = head.measureText("Lap Time"); c.drawText("Lap Time", 700f - w, 292f, head); fill.color = 0xFF2B2B2B.toInt(); c.drawRect(0f, 310f, 720f, 312f, fill) }
    }
    private fun mark(c: Canvas, x: Float, y: Float) { dot.rewind(); dot.moveTo(x + 4, y); dot.lineTo(x + 19, y); dot.lineTo(x + 15, y + 19); dot.lineTo(x, y + 19); dot.close(); c.drawPath(dot, fill) }
    private fun digit(c: Canvas, x: Float, y: Float, d: Int) { for ((n, b) in BARS.withIndex()) { fill.color = if (LIT[d][n] == '1') Color.WHITE else 0xFF121212.toInt(); c.save(); c.translate(x + b[1], y + b[2]); c.drawPath(if (b[0] == 0f) ACROSS else DOWN, fill); c.restore() } }

    private inner class Lap(val n: Int) : Row("lap$n", 91f) {
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val all = Stopwatch.laps(context); val now = n == all.size; val from = all.getOrElse(n - 1) { 0L }; val to = if (now) Stopwatch.at(context) else all.getOrElse(n) { return }
            val p = if (now) head else lap; p.color = if (lit) Color.WHITE else if (now) Look.ACCENT else Color.WHITE
            c.drawText("${n + 1}", 20f, y + 57f, p); val t = Say.lap(to - from); c.drawText(t, 700f - p.measureText(t), y + 57f, p); head.color = 0xFFD3D3D3.toInt()
        }
    }
    companion object {
        private val PLACES = floatArrayOf(0f, 127f, 223f, 348f, 444f, 572f)
        private val BARS = arrayOf(floatArrayOf(0f, 33f, 6f), floatArrayOf(1f, 77f, 15f), floatArrayOf(1f, 68f, 74f), floatArrayOf(0f, 15f, 124f), floatArrayOf(1f, 8f, 74f), floatArrayOf(1f, 17f, 15f), floatArrayOf(0f, 24f, 65f))
        private val LIT = arrayOf("1111110", "0110000", "1101101", "1111001", "0110011", "1011011", "1011111", "1110000", "1111111", "1111011")
        private fun shape(vararg p: Float) = Path().apply { moveTo(p[0], p[1]); for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1]); close() }
        private val ACROSS = shape(0f, 9f, 9f, 0f, 51f, 0f, 60f, 9f, 51f, 18f, 9f, 18f); private val DOWN = shape(19.5f, 0f, 25f, 7f, 13f, 52f, 5.5f, 58f, 0f, 51f, 12f, 6f); private val dot = Path()
    }
}

/** The timer. Dragging its handle sets it: a turn is an hour. */
class TimerFace(page: ClockPage) : Face(page, "Timer", "hourglass-medium") {
    override val top = FOOT
    private var held = false; private var at = 0f; private val turn = Turn(DIAL)
    private val number = Look.text(31f, Look.semibold, Color.WHITE, Paint.Align.CENTER); private val tiny = Look.text(12f, Look.regular, Color.WHITE, Paint.Align.CENTER); private val word = Look.text(26f, Look.regular, 0, Paint.Align.CENTER)
    private fun turn() { if (Timer.runs(context)) Timer.pause(context) else Timer.start(context); page.click() }
    private fun main() = Timer.runs(context).let { Act(if (it) "Stop" else "Start", if (it) "pause-fill" else "play-fill", "S", on = it || Timer.left(context) > 0) { turn() } }
    private fun options() = Act("Set Time", "gear", "E") { page.pages.push(TimePage(context)) }
    private fun reset() = Act("Reset", "arrow-counter-clockwise", "R", on = Timer.runs(context) || Timer.left(context) != Timer.set(context)) { Timer.reset(context) }
    override fun foot(f: Foot) { f.left = options(); f.main = main(); f.right = reset() }
    override fun acts() = listOf(main(), options(), reset(), Act("Clear", "x", on = Timer.set(context) > 0) { Timer.put(context, 0) })
    override fun letter(code: Int) = if (code == KeyEvent.KEYCODE_SPACE) { if (Timer.runs(context) || Timer.left(context) > 0) turn(); true } else false
    override fun wait() = if (Timer.runs(context)) Timer.left(context) % 1000 + 15 else 60_000L

    override fun draw(c: Canvas) {
        val s = if (held) at.roundToInt() * 60 else ((Timer.left(context) + 999) / 1000).toInt(); val a = s % 3600 / 10f
        line.color = 0xFF4C4C4C.toInt(); line.strokeWidth = 26f; val r = RectF(360f - 186.5f, DIAL - 186.5f, 360f + 186.5f, DIAL + 186.5f)
        if (s > 0 && s % 3600 == 0) c.drawOval(r, line) else if (a > 0) c.drawArc(r, -90f, a, false, line)
        line.color = 0xFF353535.toInt(); line.strokeWidth = 12f; c.drawCircle(360f, DIAL, 210f, line)
        for (m in 0 until 60) { val five = m % 5 == 0; line.color = if (five) Color.WHITE else 0xFF5B5B5B.toInt(); line.strokeWidth = if (five) 5f else 2f; c.save(); c.rotate(m * 6f, 360f, DIAL); c.drawLine(360f, DIAL - 196f, 360f, DIAL - if (m % 15 == 0) 168f else if (five) 174f else 186f, line); c.restore() }
        for (n in 0 until 12) { val t = n * PI / 6; c.drawText("${n * 5}", 360f + (134 * sin(t)).toFloat(), DIAL + 11f - (134 * cos(t)).toFloat(), number) }
        line.color = 0xFF353535.toInt(); line.strokeWidth = 2f; c.drawCircle(360f, DIAL + 79.5f, 33f, line)
        for (n in 0 until 6) { val t = n * PI / 3; c.drawText("$n", 360f + (21 * sin(t)).toFloat(), DIAL + 83.5f - (21 * cos(t)).toFloat(), tiny) }
        fill.color = PM; c.save(); c.rotate(s / 3600 % 6 * 60f, 360f, DIAL + 79.5f); c.drawRoundRect(358.5f, DIAL + 57.5f, 361.5f, DIAL + 79.5f, 1.5f, 1.5f, fill); c.restore()
        val t = Say.left(s); val w = maxOf(112f, word.measureText(t) + 24f) / 2; line.color = 0xFF8A8A8A.toInt(); c.drawRoundRect(360f - w, DIAL - 86f, 360f + w, DIAL - 44f, 8f, 8f, line); word.color = if (held) PM else 0xFFD3D3D3.toInt(); c.drawText(t, 360f, DIAL - 56f, word)
        c.save(); c.rotate(a, 360f, DIAL); c.drawRoundRect(358f, DIAL - 118f, 362f, DIAL, 2f, 2f, fill); c.drawCircle(360f, DIAL, 6.5f, fill)
        c.translate(360f, DIAL - 210f); c.save(); c.rotate(45f, 0f, -30f); c.drawRect(-15f, -45f, 15f, -15f, fill); c.restore()
        if (held) { fill.color = 0xFF5A5A5A.toInt(); c.drawCircle(0f, -30f, 30f, fill); fill.color = PM }; c.drawCircle(0f, if (held) -30f else -38f, 22f, fill); c.restore()
    }
    override fun grab(x: Float, y: Float): Boolean { if (Timer.runs(context) || hypot(x - 360f, y - DIAL) !in 150f..290f) return false; held = true; at = ((Timer.left(context) + 30_000) / 60_000).toFloat(); turn.grab(x, y); return true }
    override fun drag(x: Float, y: Float) { at = (at + turn.by(x, y) / 6f).coerceIn(0f, 1439f) }
    override fun let(kept: Boolean) { held = false; val ms = at.roundToInt() * 60_000L; if (kept && ms != Timer.left(context)) Timer.put(context, ms) else page.load() }
    companion object { private const val DIAL = 332f; const val FOOT = dev.tenshell.kit.Page.FOOT }
}

/** Hour, minute and second wheels for the timer. */
class TimePage(context: android.content.Context) : FormPage(context) {
    override val name = "Timer"
    override val accept = "Set"
    private val first = (Timer.set(context) / 1000).toInt(); private var s = first
    override val ready get() = s > 0
    private fun turned(n: Int, by: Int): Int { val h = s / 3600; val m = s / 60 % 60; val x = s % 60; return when (n) { 0 -> (h + by).mod(24) * 3600 + m * 60 + x; 1 -> h * 3600 + (m + by).mod(60) * 60 + x; else -> h * 3600 + m * 60 + (x + by).mod(60) } }
    private val wheels = Wheels(WheelBox.WIDE, { n, i -> turned(n, i).let { when (n) { 0 -> "${it / 3600}" to "hours"; 1 -> "${it / 60 % 60}" to "minutes"; else -> "${it % 60}" to "seconds" } } }) { n, by -> s = turned(n, by); invalidate() }
    init { foot.visibility = GONE; parts += Gap(18f); val b = WheelBox("Set Time", { Say.left(s) }) { wheels }; parts += b; arrange(); b.out() }
    override val bottomEdge get() = H - lift
    override fun save() { Timer.put(context, s * 1000L); pages.pop() }
}
