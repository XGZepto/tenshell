package dev.tenshell.system

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioManager
import android.net.Uri
import android.provider.CalendarContract
import android.service.notification.StatusBarNotification
import android.text.format.DateFormat
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import dev.tenshell.hub.Going
import dev.tenshell.hub.AppTalk
import dev.tenshell.hub.Notices
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Glide
import dev.tenshell.phone.CallActivity
import dev.tenshell.phone.Lines
import dev.tenshell.ui.Look
import dev.tenshell.ui.early
import dev.tenshell.ui.loud
import java.util.Date
import kotlin.math.abs
import kotlin.math.max

/** BB10's card for what is due: an event, a task, an alarm. It stands until it is answered. White in both themes. */
class Reminder(context: Context) : View(context) {
    /** [start], [place], [colour]: what the calendar knows of it. */
    private class Due(val n: StatusBarNotification, val title: String, val text: String, val alarm: Boolean, val timer: Boolean, val start: Long, val place: String, val colour: Int)
    private class Zone(val r: RectF, val name: String, val icon: String? = null, val on: Boolean = true, val foot: Boolean = false, val row: Boolean = false, val run: () -> Unit)

    private var all = listOf<Due>(); private var open: String? = null; private var choosing: Due? = null
    private var zones = listOf<Zone>(); private var lit: String? = null; private var pressed: Zone? = null
    private var down = 0f; private var slid = 0f; private var from = 0f; private var pulled = false
    private val shown: Glide = Glide { faded() }
    private fun faded() { if (shown.at <= 0f && all.isEmpty()) visibility = GONE; invalidate() }
    private val window: Overlay

    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; setShadowLayer(22f, 0f, 6f, 0x47000000) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val head = Look.text(24f, Look.bold, 0xFF969696.toInt())
    private val title = Look.text(36f, Look.semibold, INK); private val time = Look.text(36f, Look.light, INK); private val late = Look.text(36f, Look.light, 0xFFD9282D.toInt())
    private val line = Look.text(32f, Look.semibold, INK); private val under = Look.text(28f, Look.light, INK); private val body = Look.text(32f, Look.regular, INK)
    private val clock = Look.text(76f, Look.light, INK); private val button = Look.text(32f, Look.semibold, INK, Paint.Align.CENTER); private val tile = Look.text(20f, Look.regular, INK, Paint.Align.CENTER)

    init {
        visibility = GONE; isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false
        window = Overlay(context, this, "TenShellReminder", WindowManager.LayoutParams.MATCH_PARENT, touch = true)
    }
    fun close() = window.close()
    val up get() = all.isNotEmpty()

    /** Looks again at what stands: something came or went, or the phone was unlocked. */
    fun look() = Desk.work.execute {
        val list = try { Notices.due().map(::due) } catch (e: Exception) { Log.w(TAG, "due", e); emptyList() }
        post { settle(list) }
    }
    private fun settle(list: List<Due>) {
        // On a locked phone only an alarm speaks up; the rest waits for the unlock.
        // A call comes before them all.
        val now = if (Lines.ringing != null || CallActivity.front) emptyList() else if (ShellService.cover?.up == true) list.filter { it.alarm } else list
        // On the bedside clock an alarm rings in the clock itself.
        val night = ShellService.cover?.bed == true; bed = if (night) now.filter { it.alarm && !it.timer && own(it, "snooze", "dismiss", "stop") != null } else emptyList()
        ShellService.cover?.ring(bed.firstOrNull()?.title)
        val was = all; all = (now - bed.toSet()).sortedBy { if (it.alarm) 0L else it.start }
        if (all.none { it.n.key == choosing?.n?.key }) choosing = null
        if (all.size < 2 || all.none { it.n.key == open }) open = null
        if (was.isEmpty() && all.isNotEmpty()) { visibility = VISIBLE; lit = null; slid = 0f; window.keys = true; shown.set(0f); shown.go(1f, 200f, 50); ShellService.preview?.aside(); removeCallbacks(tick); postDelayed(tick, 5000) }
        else if (was.isNotEmpty() && all.isEmpty()) { window.keys = false; removeCallbacks(tick); gone = was; shown.go(0f, 170f, ease = Swipe::outQuad) }
        invalidate()
    }
    private var bed = listOf<Due>()
    /** The bedside clock was touched while they rang: put off, or stopped where there is no putting off. */
    fun quiet() { val l = bed; bed = emptyList(); ShellService.cover?.ring(null); val (later, over) = l.partition { own(it, "snooze") != null }; if (later.isNotEmpty()) snooze(later); if (over.isNotEmpty()) dismiss(over) }
    private var gone = listOf<Due>()
    private val tick = object : Runnable { override fun run() { invalidate(); postDelayed(this, 5000) } }

    private fun due(n: StatusBarNotification): Due {
        val x = n.notification.extras; val measured = Going.measured(context, n.notification); val timer = measured.isNotEmpty(); val alarm = timer || n.notification.category == Notification.CATEGORY_ALARM
        val name = if (timer) measured[0].label?.toString().orEmpty() else x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(); val text = x.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        var start = 0L; var place = ""; var colour = n.notification.color.takeIf { it != 0 } ?: Look.ACCENT
        if (!alarm) try {
            val a = CalendarContract.CalendarAlerts.CONTENT_URI
            context.contentResolver.query(a, arrayOf("begin", "eventLocation", "calendar_color", "title"), "state=1", null, "begin DESC")?.use { c ->
                while (c.moveToNext()) if (c.getString(3).orEmpty() == name) { start = c.getLong(0); place = c.getString(1).orEmpty(); colour = c.getInt(2) or 0xFF000000.toInt(); break }
            }
        } catch (e: SecurityException) { Log.w(TAG, "calendar", e) }
        return Due(n, name.ifEmpty { if (timer) "Timer" else AppTalk.label(context, n.packageName) }, text, alarm, timer, start, place, colour)
    }

    // ---- what can be done

    private fun own(d: Due, vararg words: String) = d.n.notification.actions.orEmpty().firstOrNull { a -> words.any { a.title?.toString()?.lowercase()?.contains(it) == true } }
    private fun dismiss(l: List<Due>) { for (d in l) { val a = own(d, "dismiss", "stop"); if (d.alarm && a != null) Notices.fire(context, a.actionIntent) else Notices.remove(d.n.key) }; settle(all - l.toSet()) }
    private fun snooze(l: List<Due>, ms: Long = 0) {
        for (d in l) { val a = own(d, "snooze"); if (ms == 0L && a != null) Notices.fire(context, a.actionIntent) else Notices.later(d.n.key, if (ms == 0L) 300_000L else ms) }
        choosing = null; settle(all - l.toSet())
    }
    private fun show(d: Due) { Notices.fire(context, d.n.notification.contentIntent); Notices.remove(d.n.key); settle(all - d) }
    private fun tiles(d: Due) = listOfNotNull(
        Triple("Open", "calendar-blank") { show(d) },
        if (d.place.isEmpty()) null else Triple("View Map", "map-pin") { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(d.place))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Go.plain()) } catch (e: Exception) {}; settle(all - d) },
        Triple("Custom Snooze", "alarm") { choosing = d; slid = 0f; lit = null; invalidate() },
    )
    private fun times(d: Due): List<Triple<String, Long, Boolean>> {
        val now = System.currentTimeMillis()
        val before = if (d.start > 0) listOf(60, 30, 15, 10, 5, 0).map { m -> Triple(when (m) { 60 -> "1 hour before start"; 0 -> "At start"; else -> "$m minutes before start" }, d.start - m * 60_000L - now, d.start - m * 60_000L > now) } else emptyList()
        return before + listOf(5, 10, 15, 30).map { Triple("$it minutes", it * 60_000L, true) }
    }
    private fun far(d: Due): Pair<String, String> {
        if (d.start == 0L) return d.text to ""
        val now = System.currentTimeMillis(); val m = Math.round((d.start - now) / 60_000.0); val a = abs(m)
        val at = DateFormat.getTimeFormat(context).format(Date(d.start))
        val long = when { a >= 2880 -> "${a / 1440} days"; a >= 120 -> "${a / 60} hours"; a >= 60 -> "1 hour"; a == 1L -> "1 min"; else -> "$a mins" }
        return "$at " to when { a == 0L -> "(Now)"; m > 0 -> "(in $long)"; else -> "($long ago)" }
    }

    // ---- drawing

    override fun onDraw(c: Canvas) {
        val s = shown.at; val list = all.ifEmpty { gone }
        if (s <= 0f || list.isEmpty()) return
        c.drawColor(Color.argb((204 * s * s).toInt(), 0, 0, 0))
        val z = ArrayList<Zone>(); val layer = c.saveLayerAlpha(0f, 0f, 720f, 720f, (255 * s).toInt())
        if (all.isNotEmpty()) c.scale(.7f + .3f * s, .7f + .3f * s, 360f, 323f)
        val d = choosing
        if (d != null) choice(c, d, z) else if (list.size == 1) one(c, list[0], z) else several(c, list, z)
        for (n in z) if (n.foot) foot(c, n)
        c.restoreToCount(layer); zones = z
    }

    private fun ground(c: Canvas, left: Float, tall: Float): Float { val y = max(56f, (720f - tall) / 2 - 37f); c.drawRect(left, y, 720f - left, y + tall, card); return y }
    private fun feet(z: MutableList<Zone>, left: Float, y: Float, vararg a: Pair<String, () -> Unit>) {
        val w = (720f - 2 * left - 2f * (a.size - 1)) / a.size
        for ((n, b) in a.withIndex()) z += Zone(RectF(left + n * (w + 2f), y + 2f, left + n * (w + 2f) + w, y + FOOT), b.first, foot = true, run = b.second)
    }
    private fun foot(c: Canvas, z: Zone) {
        val on = z.name == lit
        fill.color = 0xFFE5E5E5.toInt(); c.drawRect(z.r.left, z.r.top - 2f, z.r.right + 2f, z.r.top, fill); c.drawRect(z.r.right, z.r.top, minOf(z.r.right + 2f, 704f), z.r.bottom, fill)
        fill.color = if (on) Look.FOCUS else 0xFFF0F0F0.toInt(); c.drawRect(z.r, fill)
        if (pressed === z || pressed?.name == z.name) { fill.color = 0x1A000000; c.drawRect(z.r, fill) }
        button.color = if (on) Color.WHITE else 0xFF323232.toInt(); c.drawText(z.name, z.r.centerX(), z.r.centerY() + 11f, button)
    }

    private fun one(c: Canvas, d: Due, z: MutableList<Zone>) {
        if (d.alarm) {
            val name = d.title.takeIf { it.isNotEmpty() && !it.equals("alarm", true) && !it.equals("timer", true) }; val tall = 156f + (if (name != null) 58f else 0f) + FOOT
            val y = ground(c, SIDE, tall)
            c.drawText(if (d.timer) "Timer" else "Alarm", SIDE + 24f, y + 52f, head); c.drawText(if (d.timer) "0:00" else DateFormat.getTimeFormat(context).format(Date()), SIDE + 24f, y + 130f, clock)
            name?.let { Look.short(it, body, 572f).let { t -> c.drawText(t, 0, t.length, SIDE + 24f, y + 180f, body) } }
            val put = own(d, "snooze") != null; val longer = if (d.timer) own(d, "min", "+") else null
            if (longer != null) { feet(z, SIDE, y + tall - FOOT, "Dismiss" to { dismiss(listOf(d)) }, longer.title.toString() to { Notices.fire(context, longer.actionIntent); settle(all - d) }); return }
            if (put) feet(z, SIDE, y + tall - FOOT, "Dismiss" to { dismiss(listOf(d)) }, "Snooze" to { snooze(listOf(d)) }) else feet(z, SIDE, y + tall - FOOT, "Dismiss" to { dismiss(listOf(d)) })
            return
        }
        val low = if (d.place.isEmpty()) 116f else 164f; val y = ground(c, SIDE, 28f + 44f + low + TILE + FOOT)
        c.drawText(if (d.start > 0) "Calendar Notification" else "${AppTalk.label(context, d.n.packageName)} Notification", SIDE + 24f, y + 58f, head)
        val b = y + 72f
        fill.color = d.colour; c.drawCircle(SIDE + 48f, b + 28f, 8f, fill)
        Look.short(d.title, title, 524f).let { c.drawText(it, 0, it.length, SIDE + 72f, b + 39f, title) }
        val (at, far) = far(d); Look.short(at, time, 524f).let { c.drawText(it, 0, it.length, SIDE + 72f, b + 85f, time) }; c.drawText(far, SIDE + 72f + time.measureText(at), b + 85f, late)
        if (d.place.isNotEmpty()) { Look.icon(c, "map-pin", SIDE + 48f, b + 124f, 36f, INK); Look.short(d.place, body, 524f).let { c.drawText(it, 0, it.length, SIDE + 72f, b + 135f, body) } }
        tiles(c, d, b + low, z)
        feet(z, SIDE, b + low + TILE, "Dismiss" to { dismiss(listOf(d)) }, "Snooze (5 mins)" to { snooze(listOf(d)) })
    }

    private fun tiles(c: Canvas, d: Due, y: Float, z: MutableList<Zone>) {
        var x = SIDE
        for ((n, t) in tiles(d).withIndex()) {
            if (n > 0) { fill.color = 0xFFE5E5E5.toInt(); c.drawRect(x, y + 16f, x + 2f, y + 96f, fill); x += 2f }
            val q = Zone(RectF(x, y, x + 155f, y + TILE), t.first, t.second, run = t.third); val on = lit == q.name; z += q
            if (on || pressed?.name == q.name) { fill.color = if (on) Look.FOCUS else 0x1A000000; c.drawRect(q.r, fill) }
            Look.icon(c, t.second, q.r.centerX(), y + 44f, 48f, if (on) Color.WHITE else INK); tile.color = if (on) Color.WHITE else INK; c.drawText(t.first, q.r.centerX(), y + 94f, tile); x += 155f
        }
    }

    private fun several(c: Canvas, l: List<Due>, z: MutableList<Zone>) {
        val room = if (l.size == 2) 228f else 340f; val y = ground(c, SIDE, 28f + 44f + room + FOOT)
        c.drawText(if (l.all { it.start > 0 }) "Calendar Notification (${l.size})" else "Notifications (${l.size})", SIDE + 24f, y + 58f, head)
        val t = y + 72f; val whole = l.size * 114f + if (open != null) TILE else 0f; slid = slid.coerceIn(0f, max(0f, whole - room)); end = max(0f, whole - room)
        c.save(); c.clipRect(SIDE, t, 720f - SIDE, t + room)
        var r = t - slid
        for (d in l) {
            val key = d.n.key; val mine = Zone(RectF(SIDE, r, 720f - SIDE - 98f, r + 112f), "row $key", row = true) { open = if (open == key) null else key; invalidate() }
            val x = Zone(RectF(720f - SIDE - 96f, r, 720f - SIDE, r + 112f), "x $key", row = true) { dismiss(listOf(d)) }
            val on = open == key || lit == mine.name || pressed?.name == mine.name
            if (on) { fill.color = Look.FOCUS; c.drawRect(mine.r, fill) }
            val a = if (!on && open != null) 102 else 255; val ink = if (on) Color.WHITE else INK
            fill.color = d.colour; fill.alpha = a; c.drawCircle(SIDE + 48f, r + 43f, 8f, fill)
            line.color = ink; line.alpha = a; Look.short(d.title, line, 434f).let { c.drawText(it, 0, it.length, SIDE + 72f, r + 52f, line) }
            val (at, far) = if (d.alarm) (if (d.timer) "Timer" else "Alarm") to "" else far(d); under.color = ink; under.alpha = a; Look.short(at, under, 434f).let { c.drawText(it, 0, it.length, SIDE + 72f, r + 87f, under) }
            val w = under.measureText(at); under.color = if (on) Color.WHITE else late.color; under.alpha = a; c.drawText(far, SIDE + 72f + w, r + 87f, under)
            fill.color = 0xFFE6E6E6.toInt(); c.drawRect(720f - SIDE - 98f, r + 16f, 720f - SIDE - 96f, r + 96f, fill)
            if (lit == x.name) { fill.color = Look.FOCUS; c.drawRect(x.r, fill) }
            Look.icon(c, "x", x.r.centerX(), r + 56f, 32f, if (lit == x.name) Color.WHITE else INK)
            z += mine; z += x; r += 112f
            if (open == key) { tiles(c, d, r, z); r += TILE }
            fill.color = 0xFFE6E6E6.toInt(); c.drawRect(SIDE, r, 720f - SIDE, r + 2f, fill); r += 2f
        }
        c.restore()
        feet(z, SIDE, t + room, "Dismiss All" to { dismiss(all) }, "Snooze All" to { snooze(all) })
    }
    private var end = 0f

    private fun choice(c: Canvas, d: Due, z: MutableList<Zone>) {
        val l = times(d); val room = minOf(447f, l.size * 80f); val y = ground(c, 16f, 115f + room + FOOT)
        title.typeface = Look.regular; c.drawText("Snooze", 40f, y + 70f, title); title.typeface = Look.semibold
        end = max(0f, l.size * 80f - room); slid = slid.coerceIn(0f, end); val t = y + 115f
        c.save(); c.clipRect(16f, t, 704f, t + room)
        for ((n, i) in l.withIndex()) {
            val r = t + n * 80f - slid; val q = Zone(RectF(16f, r, 704f, r + 80f), i.first, on = i.third, row = true) { snooze(listOf(d), i.second) }; val on = lit == q.name || pressed?.name == q.name; z += q
            if (on) { fill.color = Look.FOCUS; c.drawRect(q.r, fill) }
            fill.color = 0xFFE6E6E6.toInt(); c.drawRect(16f, r + 78f, 704f, r + 80f, fill)
            body.color = if (on) Color.WHITE else if (i.third) INK else 0xFFC8C8C8.toInt(); c.drawText(i.first, 34f, r + 51f, body); body.color = INK
        }
        c.restore()
        feet(z, 16f, t + room, "Cancel" to { choosing = null; slid = 0f; lit = null; invalidate() })
    }

    // ---- the finger and the keys

    private fun at(x: Float, y: Float) = zones.firstOrNull { it.foot && it.on && it.r.contains(x, y) } ?: zones.firstOrNull { !it.foot && it.on && it.r.contains(x, y) }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (all.isEmpty()) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lit = null; pressed = at(e.x, e.y); down = e.y; from = slid; pulled = false }
            MotionEvent.ACTION_MOVE -> { if (end > 0f && abs(e.y - down) > 16f) { pulled = true; pressed = null }; if (pulled) slid = (from + down - e.y).coerceIn(0f, end) else if (pressed != null && at(e.x, e.y)?.name != pressed?.name) pressed = null }
            MotionEvent.ACTION_UP -> { val z = pressed; pressed = null; z?.run?.invoke() }
            MotionEvent.ACTION_CANCEL -> pressed = null
        }
        invalidate(); return true
    }

    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        // While it rings, the volume keys are for the alarm.
        if ((code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) && all.any { (it.alarm || it.timer) && it.n.isOngoing }) {
            context.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_ALARM, if (code == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); return true
        }
        if (loud(code)) return false
        val here = zones.firstOrNull { it.name == lit }
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                // The first move lights what is meant to be pressed: the last button.
                if (here == null) lit = zones.lastOrNull { it.foot }?.name
                else {
                    val h = here.r; val sign = if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1; val across = code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT
                    zones.filter { it.on && it !== here && (if (across) sign * (it.r.centerX() - h.centerX()) > 2f && it.r.top < h.bottom && it.r.bottom > h.top else sign * (it.r.centerY() - h.centerY()) > 2f) }
                        .minByOrNull { if (across) abs(it.r.centerX() - h.centerX()) else abs(it.r.centerY() - h.centerY()) * 10 + abs(it.r.centerX() - h.centerX()) }?.let { n ->
                            lit = n.name
                            // Into sight, if the list hides it.
                            val foot = zones.first { it.foot }.r.top; val head = foot - if (choosing != null) minOf(447f, zones.count { it.row } * 80f) else if (all.size == 2) 228f else 340f
                            if (!n.foot) { if (n.r.bottom > foot) slid += n.r.bottom - foot else if (n.r.top < head) slid -= head - n.r.top }
                        }
                }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) here?.run?.invoke()
            KeyEvent.KEYCODE_BACK -> if (choosing != null) { choosing = null; slid = 0f; lit = null }
            else -> return super.onKeyDown(code, e)
        }
        invalidate(); return true
    }

    private companion object { const val SIDE = 50f; const val FOOT = 82f; const val TILE = 112f; val INK = 0xFF262626.toInt() }
}
