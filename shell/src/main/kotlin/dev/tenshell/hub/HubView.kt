package dev.tenshell.hub

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import dev.tenshell.home.HomeActivity
import dev.tenshell.system.Go
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import java.util.Calendar
import java.util.Date
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The Hub, on the Classic's measures. Its side panel stands still underneath; the page slides off it. */
class HubView(context: Context) : View(context) {
    private class Row(val top: Float, val height: Float, val band: String?, val item: HubItem?)
    private class Entry(val icon: String, val name: String, val kind: Kind?)

    private val entries = listOf(
        Entry("tray-fill", "Hub", null), Entry("chat-circle-text-fill", "Text Messages", Kind.MESSAGE),
        Entry("phone-fill", "Calls", Kind.CALL), Entry("bell-fill", "Notifications", Kind.NOTICE),
    )
    private var entry = entries[0]
    private val items = HubItems(context) { layout() }
    private var rows = listOf<Row>()
    private val scroll = Scroll()
    private var focus: String? = null
    private var pressed: String? = null
    private var search: String? = null
    private var dim = 0f
    private var colors = Look.colors(context)
    private var lineSeen = 0L

    val unread get() = items.all.any { it.unread }
    val stacks get() = items.stacks()
    var news: (() -> Unit)? = null

    private val title = Look.text(38f, Look.semibold, 0)
    private val band = Look.words(24f, Look.semibold, 0)
    private val sender = Look.words(36f, Look.regular, 0)
    private val preview = Look.words(28f, Look.light, 0)
    private val time = Look.words(24f, Look.regular, 0, Paint.Align.RIGHT)
    private val small = Look.text(19f, Look.regular, 0, Paint.Align.CENTER)
    private val side = Look.words(36f, Look.regular, Color.WHITE)
    private val count = Look.text(17f, Look.semibold, Color.WHITE, Paint.Align.CENTER)
    private val empty = Look.words(28f, Look.regular, 0, Paint.Align.CENTER)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)

    // Rows and bands grow with the type, 88 and 40 at the normal size.
    private val k = max(1f, Look.scale)
    private val ROW = (88f * k).roundToInt().toFloat()
    private val BAND = (40f * k).roundToInt().toFloat()

    init { defaultFocusHighlightEnabled = false }

    fun refresh() { colors = Look.colors(context); items.soon(); invalidate() }
    /** While home is held off it the Hub stands in the shade: at its sides most, a little at its foot. */
    fun shade(on: Boolean) { if (shaded != on) { shaded = on; shadeAt = System.nanoTime() / 1_000_000; invalidate() } }
    private var shaded = false; private var shadeAt = 0L
    private val shadow = Paint()
    private fun shadeOver(c: Canvas) {
        val t = ((System.nanoTime() / 1_000_000 - shadeAt) / 200f).coerceIn(0f, 1f); val k = Swipe.outQuad(t).let { if (shaded) it else 1 - it }
        if (t < 1f) postInvalidateOnAnimation()
        if (k <= 0f) return
        val w = HomeActivity.view?.translationX?.takeIf { it > 0f } ?: W
        fun ink(a: Float) = Color.argb((a * k * 255).toInt(), 0, 0, 0)
        fill.color = ink(.04f); c.drawRect(0f, BAR, w, H, fill)
        shadow.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(ink(.28f), 0, 0, ink(.28f)), floatArrayOf(0f, .3f, .7f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, BAR, w, H, shadow)
        shadow.shader = LinearGradient(0f, H * .6f, 0f, H, 0, ink(.12f), Shader.TileMode.CLAMP); c.drawRect(0f, H * .6f, w, H, shadow)
        if (shaded) postInvalidateOnAnimation()
    }

    fun dim(to: Float) { if (dim != to) { dim = to; invalidate() } }

    private fun layout() {
        val q = search?.trim().orEmpty()
        val list = items.all.filter { (entry.kind == null || it.kind == entry.kind) && (q.isEmpty() || it.title.contains(q, true) || it.text.contains(q, true)) }
        val out = ArrayList<Row>(); var y = 0f; var day = ""
        val format = DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMMyyyy")
        for (i in list) {
            val d = DateFormat.format(format, Date(i.time)).toString()
            if (d != day) { out += Row(y, BAND, d, null); y += BAND; day = d }
            out += Row(y, ROW, null, i); y += ROW
        }
        rows = out
        scroll.end = max(0f, y - (FOOT - TOP))
        if (scroll.at > scroll.end && !dragging) scroll.to(scroll.end)
        news?.invoke(); invalidate()
    }

    // ---- drawing

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        if (drawer > 0f) panel(c)
        c.save(); c.translate(drawer, 0f)
        fill.color = colors.surface; c.drawRect(0f, BAR, W, H, fill)
        c.save(); c.clipRect(0f, TOP, W, FOOT)
        list(c)
        c.restore()
        head(c); foot(c)
        val lost = max(((drawer - 250f) / (OPEN - 250f)).coerceIn(0f, 1f) * .34f, dim)
        if (lost > 0f) { fill.color = Color.argb((lost * 255).toInt(), 0, 0, 0); c.drawRect(0f, BAR, W, H, fill) }
        c.restore()
        shadeOver(c)
        if (step()) postInvalidateOnAnimation()
    }

    private fun head(c: Canvas) {
        fill.color = colors.chrome; c.drawRect(0f, BAR, W, 116f, fill)
        fill.color = Look.ACCENT; c.drawRect(0f, 116f, W, TOP, fill)
        val q = search
        title.color = colors.text; title.typeface = if (q == null) Look.semibold else Look.regular
        if (q == null) c.drawText(entry.name, 18f, 94f, title)
        else {
            c.drawText(q.ifEmpty { "Search" }, 18f, 94f, title.apply { if (q.isEmpty()) color = colors.second })
            Look.icon(c, "x", 676f, 80f, 40f, colors.second)
            val x = 20f + if (q.isEmpty()) 0f else title.measureText(q)
            fill.color = Look.ACCENT; c.drawRect(x, 62f, x + 3f, 102f, fill)
        }
    }

    private fun list(c: Canvas) {
        if (rows.isEmpty()) {
            empty.color = colors.second
            c.drawText(if (search.isNullOrBlank()) "Nothing here yet" else "No matches", W / 2, 370f, empty); return
        }
        for (r in rows) {
            val y = TOP + r.top - scroll.at
            if (y > FOOT) break
            if (y + r.height < TOP) continue
            val i = r.item
            if (i == null) {
                band.color = colors.second; c.drawText(r.band!!, 18f, y + 28f * k, band)
                fill.color = colors.bandRule; c.drawRect(0f, y + BAND - 3f, W, y + BAND, fill)
                continue
            }
            val lit = i.key == focus
            if (lit || i.key == pressed) { fill.color = if (lit) Look.FOCUS else colors.pressed; c.drawRect(0f, y, W, y + ROW - 2f, fill) }
            fill.color = colors.rule; c.drawRect(0f, y + ROW - 2f, W, y + ROW, fill)
            val mark = when { lit -> Color.WHITE; !i.unread -> 0xFF8C8C8C.toInt(); i.icon == "phone-x-fill" -> 0xFFD9282D.toInt(); i.kind == Kind.MESSAGE -> 0xFF0092CC.toInt(); else -> 0xFFF5B800.toInt() }
            Look.icon(c, if (i.icon == "envelope-fill" && !i.unread) "envelope-open-fill" else i.icon, 49f, y + ROW / 2 - 1f, 52f, mark)
            time.color = if (lit) Color.WHITE else colors.second
            val at = DateFormat.getTimeFormat(context).format(Date(i.time)); c.drawText(at, 700f, y + 38f * k, time)
            sender.typeface = if (i.unread) Look.semibold else Look.regular
            sender.color = if (lit) Color.WHITE else colors.text; line(c, i.title, 94f, y + 39f * k, 590f - time.measureText(at), sender)
            preview.color = if (lit) Color.WHITE else colors.second; line(c, i.text, 94f, y + 74f * k, 606f, preview)
        }
        bar(c)
    }

    /** BB10's line at the right while the list moves. */
    private fun bar(c: Canvas) {
        if (scroll.end <= 0f) return
        val now = System.nanoTime() / 1_000_000
        if (scroll.moving || dragging) lineSeen = now
        val a = 1f - ((now - lineSeen - 520f) / 290f).coerceIn(0f, 1f)
        if (a <= 0f || lineSeen == 0L) return
        val view = FOOT - TOP; val whole = view + scroll.end
        val h = view * view / whole; val y = TOP + (view - h) * (scroll.at / scroll.end).coerceIn(0f, 1f)
        fill.color = colors.scroll; fill.alpha = (0x24 * a).toInt(); c.drawRect(W - 8f, y, W - 4f, y + h, fill)
        postInvalidateOnAnimation()
    }

    private fun line(c: Canvas, s: String, x: Float, y: Float, room: Float, p: TextPaint) {
        val t = TextUtils.ellipsize(s, p, room, TextUtils.TruncateAt.END); c.drawText(t, 0, t.length, x, y, p)
    }

    private fun foot(c: Canvas) {
        fill.color = colors.chrome; c.drawRect(0f, FOOT, W, H, fill)
        Look.icon(c, "list", 48f, 672f, 48f, colors.text)
        Look.icon(c, "magnifying-glass", 497f, 660f, 48f, colors.text)
        fill.color = Look.ACCENT; c.drawCircle(360f, 640f, 48f, fill)
        Look.icon(c, "note-pencil", 360f, 640f, 48f, Color.WHITE)
        small.color = colors.text; c.drawText("Compose", 360f, 712f, small); c.drawText("Search", 497f, 712f, small)
    }

    private fun panel(c: Canvas) {
        val y0 = entriesTop()
        for ((n, e) in entries.withIndex()) {
            val y = y0 + n * ROW
            if (e === entry) { fill.color = Look.FOCUS; c.drawRect(0f, y, OPEN, y + ROW - 2f, fill) }
            fill.color = 0xFF262626.toInt(); c.drawRect(0f, y + ROW - 2f, OPEN, y + ROW, fill)
            Look.icon(c, e.icon, 48f, y + ROW / 2 - 1f, 48f, Color.WHITE)
            c.drawText(e.name, 96f, y + ROW / 2 + 11f * k, side)
            val fresh = items.all.count { it.unread && (e.kind == null || it.kind == e.kind) }
            if (fresh > 0) {
                fill.color = 0xFFD9282D.toInt(); c.drawCircle(68f, y + 21f, 11f, fill)
                c.drawText(if (fresh > 99) "99" else "$fresh", 68f, y + 27f, count)
            }
        }
    }

    private fun entriesTop() = BAR + (H - BAR - entries.size * ROW) / 2

    // ---- moving

    private var drawer = 0f
    private var dFrom = 0f; private var dTo = 0f; private var dStart = 0L; private var dMs = 0f

    private fun slide(to: Float) { dFrom = drawer; dTo = to; dStart = 0L; dMs = max(150f, 30f * sqrt(abs(to - drawer) / 9f)); invalidate() }

    private fun step(): Boolean {
        val now = drawingTimeNanos()
        var on = scroll.step(now)
        if (dMs > 0f) {
            if (dStart == 0L) dStart = now
            val t = ((now - dStart) / 1e6f / dMs).coerceAtMost(1f)
            drawer = dFrom + (dTo - dFrom) * Swipe.outCubic(t)
            if (t >= 1f) dMs = 0f
            on = true
        }
        return on
    }

    private fun drawingTimeNanos() = android.view.Choreographer.getInstance().frameTimeNanos

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var last = 0f; private var d0 = 0f
    private var dragging = false; private var way = 0   // 1 the list, 2 the panel, 3 home

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.rawX; val y = e.rawY
        val raw = MotionEvent.obtain(e).apply { offsetLocation(x - e.x, y - e.y) }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(raw); raw.recycle()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = x; y0 = y; last = y; way = if (scroll.moving) 1 else if (y > EDGE) 4 else 0; dragging = way == 1; scroll.grab()
                d0 = drawer; dMs = 0f
                pressed = if (way == 0) rowAt(x, y)?.item?.key else null; focus = null; invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (way == 0) {
                    val dx = x - x0; val dy = y - y0
                    if (abs(dy) > SLOP && abs(dy) > abs(dx) && drawer == 0f) { way = 1; last = y0 }
                    else if (abs(dx) > SLOP && abs(dx) > abs(dy)) { way = if (dx < 0 && drawer == 0f) 3 else 2; x0 = x }
                    if (way != 0) { dragging = true; pressed = null }
                }
                when (way) {
                    1 -> { scroll.drag(y - last); last = y; invalidate() }
                    2 -> { drawer = (d0 + x - x0).coerceIn(0f, OPEN); invalidate() }
                    3 -> HomeActivity.view?.pull(x - x0)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                speed.computeCurrentVelocity(1000)
                val vx = speed.xVelocity; val vy = speed.yVelocity
                dragging = false
                when (way) {
                    0, 4 -> { if (e.actionMasked == MotionEvent.ACTION_UP) tap(x, y); pressed = null; invalidate() }
                    1 -> { scroll.release(-vy, System.nanoTime()); invalidate() }
                    2 -> slide(when { vx > 400 -> OPEN; vx < -400 -> 0f; drawer < 48 -> 0f; drawer < 192 -> ICONS; else -> OPEN })
                    3 -> HomeActivity.view?.letGo(vx)
                }
            }
        }
        return true
    }

    private fun rowAt(x: Float, y: Float): Row? {
        if (x < drawer || y < TOP || y > FOOT || drawer > ICONS) return null
        val at = y - TOP + scroll.at
        return rows.firstOrNull { at >= it.top && at < it.top + it.height }
    }

    private fun tap(x: Float, y: Float) {
        if (x < drawer) {
            entries.getOrNull(((y - entriesTop()) / ROW).toInt())?.takeIf { y >= entriesTop() }?.let { entry = it; scroll.to(0f); layout(); slide(0f) }
            return
        }
        if (drawer > ICONS) { slide(0f); return }
        when {
            y >= FOOT || (abs(x - drawer - 360f) < 52f && y > 590f) -> when {
                x - drawer < 100f -> slide(if (drawer > 0f) 0f else OPEN)
                abs(x - drawer - 360f) < 70f -> compose()
                abs(x - drawer - 497f) < 60f -> find()
            }
            y < TOP -> if (search != null && x > 630f) { search = null; layout() }
            else -> rowAt(x, y)?.item?.let(::open)
        }
    }

    private fun open(i: HubItem) = i.open(null)
    private fun compose() = context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")), Go.plain())
    private fun find() { search = ""; layout() }

    /** Back: out of the search, the panel, a single account; false when there is nothing left to leave. */
    fun back(): Boolean {
        when {
            search != null -> { search = null; layout() }
            drawer > 0f -> slide(0f)
            entry !== entries[0] -> { entry = entries[0]; scroll.to(0f); layout() }
            else -> return false
        }
        return true
    }

    // ---- keys, as on the Classic: C compose, S search, T top, B bottom, U next unread, Del delete

    fun key(code: Int, e: KeyEvent): Boolean {
        val q = search
        if (q != null) {
            if (code == KeyEvent.KEYCODE_DEL) { search = q.dropLast(1); layout(); return true }
            val ch = e.unicodeChar
            if (ch >= 32) { search = q + ch.toChar(); scroll.to(0f); layout(); return true }
        }
        val list = rows.filter { it.item != null }
        val n = list.indexOfFirst { it.item!!.key == focus }
        when (code) {
            KeyEvent.KEYCODE_DPAD_DOWN -> focus(list, if (n < 0) list.indexOfFirst { it.top >= scroll.at } else n + 1)
            KeyEvent.KEYCODE_DPAD_UP -> focus(list, if (n < 0) list.indexOfFirst { it.top >= scroll.at } else n - 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> list.getOrNull(n)?.item?.let(::open)
            KeyEvent.KEYCODE_C -> compose()
            KeyEvent.KEYCODE_S -> find()
            KeyEvent.KEYCODE_T -> focus(list, 0)
            KeyEvent.KEYCODE_B -> focus(list, list.size - 1)
            KeyEvent.KEYCODE_U -> focus(list, list.indices.firstOrNull { it > n && list[it].item!!.unread } ?: return true)
            KeyEvent.KEYCODE_DEL -> list.getOrNull(n)?.item?.remove?.invoke()
            else -> return false
        }
        return true
    }

    private fun focus(list: List<Row>, n: Int) {
        val r = list.getOrNull(n.coerceIn(0, max(0, list.size - 1))) ?: return
        focus = r.item!!.key
        val view = FOOT - TOP
        if (n <= 0) scroll.to(0f) else if (r.top < scroll.at) scroll.to(r.top) else if (r.top + ROW > scroll.at + view) scroll.to(r.top + ROW - view)
        invalidate()
    }

    private companion object {
        const val W = 720f; const val H = 720f; const val BAR = 40f; const val TOP = 120f; const val FOOT = 624f
        const val ICONS = 96f; const val OPEN = 488f; const val SLOP = 12f
        const val EDGE = 690f   // from here a swipe up is home's
    }
}
