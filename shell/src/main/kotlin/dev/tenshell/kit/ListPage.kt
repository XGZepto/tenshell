package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** A side panel entry. */
class Entry(val key: String, val icon: String, val name: String, val sub: String = "", val fresh: Int = 0, val glyph: android.graphics.Bitmap? = null, val ticked: Boolean? = null, val go: () -> Unit)

/**
 * A BlackBerry 10 list page with a title, rows under headers, a side panel, a long press menu,
 * Select More and search. Everything also works with the trackpad and keys.
 */
abstract class ListPage(context: Context) : Page(context) {
    abstract val name: String
    val paint get() = fill
    var rows = listOf<Row>(); private set
    private var tops = FloatArray(0)
    protected val scroll = Scroll()
    var lit: String? = null; private set
    protected open val empty = "Nothing here yet"
    /** The button at the right of the title bar. */
    protected open val corner: Act? = null
    protected open val cornerOn get() = false
    /** Called when the title is pressed, if [unfolds] adds an arrow to it. */
    protected open fun unfold() {}
    protected open val unfolds get() = false
    protected var unfolded = false
        set(on) { field = on; turn.go(if (on) 1f else 0f, 250f) }
    private val turn = Glide { unfolding(); invalidate() }
    /** How far the title's panel is open, 0 to 1. */
    protected val unfoldAt get() = turn.at
    protected open fun unfolding() {}
    protected open fun searched(words: String) {}
    protected open val searches get() = true
    protected open fun entries(): List<Entry> = emptyList()
    protected open val entry: String? = null
    /** Actions for several selected rows. The first two are shown in the bottom bar. */
    protected open fun picked(keys: Set<String>): List<Act> = emptyList()
    protected open val top get() = TOP
    /** The bottom of the list area. */
    protected open val foots get() = (if (searching && !footStays || unfoldAt > 0f) H else FOOT) - lift

    private val none = Look.words(28f, Look.regular, 0, Paint.Align.CENTER)
    private val side = Look.words(36f, Look.regular, Color.WHITE)
    private val sub = Look.words(24f, Look.light, 0xFF9A9A9A.toInt())
    private val count = Look.text(17f, Look.semibold, Color.WHITE, Paint.Align.CENTER)
    private val cancel = Look.text(28f, Look.semibold, Look.ACCENT, Paint.Align.RIGHT)

    /** Replaces the rows and keeps the visible position. */
    fun show(list: List<Row>) {
        val at = if (scroll.at > 0f) rows.indices.firstOrNull { tops[it] + rows[it].tall > scroll.at } else null
        val key = at?.let { rows[it].key }; val off = at?.let { scroll.at - tops[it] } ?: 0f
        rows = list
        tops = FloatArray(list.size); var y = 0f
        for (n in list.indices) { tops[n] = y; y += list[n].tall }
        scroll.end = max(0f, y - (foots - top))
        if (key != null && !scroll.moving && !dragging) list.indices.firstOrNull { list[it].key == key }?.let { scroll.to(tops[it] + off) }
        if (scroll.at > scroll.end && !dragging) scroll.to(scroll.end)
        if (lit != null && list.none { it.key == lit }) lit = null
        ticks.retainAll(list.flatMap { it.keys }.toSet())
        invalidate()
    }

    override fun lift(px: Int) { super.lift(px); scroll.end = max(0f, (if (rows.isEmpty()) 0f else tops.last() + rows.last().tall) - (foots - top)); if (scroll.at > scroll.end) scroll.to(scroll.end) }

    // ---- Drawing

    override fun onDraw(c: Canvas) {
        fill.color = Color.BLACK; c.drawRect(0f, 0f, W, H, fill)
        if (panel.at > 0f) panel(c)
        c.save(); c.translate(panel.at, 0f)
        ground(c)
        c.save(); c.clipRect(0f, top, W, foots); list(c); c.restore()
        bar(c); over(c)
        c.restore()
        if (scroll.step(dev.tenshell.system.Below.frame())) postInvalidateOnAnimation()
    }

    protected open fun ground(c: Canvas) { fill.color = colors.surface; c.drawRect(0f, 0f, W, H, fill) }
    /** Draws over the list and title bar. */
    protected open fun over(c: Canvas) {}

    override fun dispatchDraw(c: Canvas) {
        super.dispatchDraw(c)
        val lost = ((panel.at - 250f) / (OPEN - 250f)).coerceIn(0f, 1f) * .34f
        if (lost > 0f) { fill.color = Color.argb((lost * 255).toInt(), 0, 0, 0); c.drawRect(panel.at, 0f, W, H, fill) }
    }

    protected open fun bar(c: Canvas) {
        head(c)
        if (searching) {
            val menu = at == On.HEAD && headAt == 0; val out = at == On.HEAD && headAt == 1
            if (menu) { fill.color = Look.FOCUS; c.drawRect(0f, 40f, 79f, 116f, fill) } else if (out) { fill.color = Look.FOCUS; c.drawRect(603f, 40f, W, 116f, fill) }
            val from = if (entries().isEmpty()) 14f else 80f
            fill.color = if (menu) Color.WHITE else colors.text; if (from > 14f) for (i in -1..1) c.drawRect(23f, 78.5f + i * 9f, 57f, 81.5f + i * 9f, fill)
            fill.color = if (colors.bright) Color.WHITE else 0xFF191919.toInt(); c.drawRect(from, 52f, 586f, 108f, fill)
            if (!out) { fill.color = colors.bandRule; c.drawRect(602f, 52f, 603f, 106f, fill) }
            cancel.color = if (out) Color.WHITE else Look.ACCENT; c.drawText("Cancel", 701f, 90f, cancel)
            return
        }
        val lamp = at == On.HEAD
        val k = corner; val pipe = if (k != null) 603f else W
        if (lamp && headAt == 0) { fill.color = Look.FOCUS; c.drawRect(0f, 40f, pipe, 116f, fill) }
        if (lamp && headAt == 1) { fill.color = Look.FOCUS; c.drawRect(pipe + 1, 40f, W, 116f, fill) }
        big.typeface = Look.semibold; big.color = if (lamp && headAt == 0) Color.WHITE else colors.text; big.textAlign = Paint.Align.LEFT
        val t = Look.short(name, big, pipe - if (unfolds) 90f else 30f); c.drawText(t, 0, t.length, 18f, 94f, big)
        if (unfolds) {
            c.save(); c.rotate(180f * turn.at, pipe - 38f, 80f); fill.color = big.color; fill.strokeWidth = 3f; fill.strokeCap = Paint.Cap.ROUND
            c.drawLine(pipe - 49f, 75f, pipe - 38f, 86f, fill); c.drawLine(pipe - 38f, 86f, pipe - 27f, 75f, fill); fill.strokeCap = Paint.Cap.BUTT; c.restore()
        }
        if (k != null) {
            fill.color = colors.bandRule; c.drawRect(603f, 55f, 604f, 103f, fill)
            Look.mark(c, if (k.icon == "list-checks") "corner-select" else k.icon, 667f, if (k.icon == "list-checks") 82f else 80f, if (lamp && headAt == 1) Color.WHITE else if (cornerOn) Look.ACCENT else colors.text)
        }
    }

    /** How far the rows are pushed down by a panel opened from the title. */
    protected open val drop get() = 0f

    /** How far the rows are moved sideways by a swipe between pages of rows. */
    protected open val across get() = 0f

    private fun list(c: Canvas) {
        c.translate(across, drop)
        if (rows.isEmpty()) {
            none.color = colors.second
            c.drawText(if (searching && words.isNotBlank()) "No matches" else empty, W / 2, (top + foots) / 2, none); return
        }
        for (n in rows.indices) {
            val r = rows[n]; val y = top + tops[n] - scroll.at + shift(r.key)
            if (y > foots + r.tall) break
            if (y + r.tall >= top) row(c, n, r, y)
        }
        // The current header stays at the top while its rows scroll under it.
        val b = rows.indices.lastOrNull { rows[it].stays && tops[it] <= scroll.at } ?: -1
        if (b >= 0 && scroll.at > tops[b]) {
            val next = (b + 1 until rows.size).firstOrNull { rows[it].stays }?.let { tops[it] - scroll.at - rows[b].tall } ?: 0f
            rows[b].draw(c, this, top + minOf(0f, next), at == On.LIST && rows[b].key == lit)
        }
        line(c)
        c.translate(-across, -drop)
    }

    /** A row's vertical offset while other content makes room. */
    protected open fun shift(key: String) = 0f

    private fun row(c: Canvas, n: Int, r: Row, y: Float) {
        val on = (at == On.LIST && r.key == lit && litCell == null) || r.key == held
        if (!r.lights || r.own) { r.draw(c, this, y, on); return }
        val tick = slid[r.key]?.at ?: 0f
        val foot = y + r.tall - 2f
        if (tick > 0f && !on) { fill.color = Look.fade(if (colors.bright) 0xFFD5E9EF.toInt() else 0xFF14323E.toInt(), tick); c.drawRect(0f, y, W, foot, fill) }
        if (on) { fill.color = Look.FOCUS; c.drawRect(0f, y, W, foot, fill) }
        if (r.key == pressed) {
            val t = SystemClock.uptimeMillis() - pressedAt
            if (t < 100) postInvalidateDelayed(100 - t) else { fill.color = press; c.drawRect(0f, y, W, foot, fill) }
        } else if (r.key == faded && fade.at > 0f) { fill.color = Look.fade(press, fade.at); c.drawRect(0f, y, W, foot, fill) }
        fill.color = colors.rule; c.drawRect(0f, foot, W, foot + 2f, fill)
        val shrink = leaving[r.key]
        c.save(); c.clipRect(0f, y, W, y + r.tall)
        if (shrink != null) c.scale(1f, shrink.at, 0f, y)
        if (tick > 0f) {
            fill.color = Look.ACCENT; c.drawRect(40f * tick - 40f, y, 40f * tick, foot, fill); Look.icon(c, "check-bold", 40f * tick - 20f, y + r.tall / 2 - 1, 26f, Color.WHITE)
            c.translate(40f * tick, 0f)
        }
        r.draw(c, this, y, on)
        c.restore()
    }

    private val press get() = if (colors.bright) 0x1A000000 else 0x26FFFFFF

    /** The BlackBerry 10 scroll bar, shown while the list scrolls. */
    private var seen = 0L
    private fun line(c: Canvas) {
        if (scroll.end <= 0f) return
        val now = System.nanoTime() / 1_000_000
        if (scroll.moving || dragging) seen = now
        val a = 1f - ((now - seen - 520f) / 290f).coerceIn(0f, 1f)
        if (a <= 0f || seen == 0L) return
        val view = foots - top; val h = view * view / (view + scroll.end); val y = top + (view - h) * (scroll.at / scroll.end).coerceIn(0f, 1f)
        fill.color = colors.scroll; fill.alpha = (0x24 * a).toInt(); c.drawRect(W - 8f, y, W - 4f, y + h, fill)
        postInvalidateOnAnimation()
    }

    // ---- Side panel, which the page slides aside to show

    protected val panel: Glide = Glide { foot.translationX = panelX; unfolding(); pick?.translationX = panelX; field?.translationX = panelX; invalidate() }
    protected val panelX: Float get() = panel.at
    private var panelLit = -1
    val panelOut get() = panel.to > 0f
    protected fun slide(to: Float) { if (to == 0f) panelLit = -1; panel.go(to, Glide.ms(to - panel.at)) }

    private fun panel(c: Canvas) {
        val list = entries(); val tall = (88f * Type.k).roundToInt().toFloat(); val y0 = entriesTop(list.size, tall)
        c.save(); c.clipRect(0f, BAR, OPEN, H)
        for ((n, e) in list.withIndex()) {
            val y = y0 + n * tall
            if (e.key == entry) { fill.color = Look.FOCUS; c.drawRect(0f, y, OPEN, y + tall - 2f, fill) }
            if (n == panelLit) { fill.color = if (e.key == entry) 0x33FFFFFF else 0xFF2F2F2F.toInt(); c.drawRect(0f, y, OPEN, y + tall - 2f, fill) }
            fill.color = 0xFF191919.toInt(); c.drawRect(0f, y + tall - 2f, OPEN, y + tall, fill)
            if (e.glyph != null) Look.glyph(c, e.glyph, 48f, y + tall / 2 - 1f, 60f, Color.WHITE) else Look.mark(c, e.icon, 48f, y + tall / 2 - 1f, Color.WHITE)
            if (e.ticked == true) Look.icon(c, "check-bold", OPEN - 40f, y + tall / 2 - 1f, 36f, Look.ACCENT)
            c.drawText(Look.short(e.name, side, OPEN - 110f).toString(), 97f, y + if (e.sub.isEmpty()) tall / 2 + 12f * Type.k else 40f * Type.k, side)
            if (e.sub.isNotEmpty()) c.drawText(e.sub, 97f, y + 73f * Type.k, sub)
            if (e.fresh > 0) {
                Look.spark(c, 68f, y + 22f, 11f)
                fill.color = Color.BLACK; c.drawCircle(48f, y + tall - 14f, 11f, fill); c.drawText(if (e.fresh > 99) "99" else "${e.fresh}", 48f, y + tall - 8f, count)
            }
        }
        c.restore()
    }
    private var panelScroll = 0f
    private fun entriesTop(n: Int, tall: Float) = BAR + max(0f, (H - BAR - n * tall) / 2) - panelScroll
    private fun entryAt(y: Float): Entry? { val l = entries(); val tall = (88f * Type.k).roundToInt().toFloat(); val t = entriesTop(l.size, tall); return if (y < t) null else l.getOrNull(((y - t) / tall).toInt()) }

    // ---- Touch

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var last = 0f; private var p0 = 0f
    protected var dragging = false; private set
    private var way = 0     // 1 list, 2 panel, 3 left swipe, 4 taps only, 5 menu, 6 panel scroll
    protected var held: String? = null
    private var heldCell: Act? = null
    private var pressedRow: String? = null
    protected var pressed: String? = null; private set
    private var pressedAt = 0L
    fun presses(key: String) = pressed == key && (SystemClock.uptimeMillis() - pressedAt >= 100 || run { postInvalidateDelayed(100); false })
    var pressedCell: Act? = null; private set
    /** The focused cell in the focused row, or -1 for the row. It is kept when moving between rows. */
    private var cell = -1
    private var kindLit: Any? = null
    private val litCell: Act? get() {
        val r = litRow ?: return null
        if (picking != null && !r.grid) return null
        if (cell == LEFT && r.left != null) return r.left
        return if (cell < 0 && r.whole) null else r.cells.getOrNull(cell.coerceIn(0, max(0, r.cells.size - 1)))
    }
    fun lights(a: Act) = at == On.LIST && litCell === a || heldCell === a
    private var faded: String? = null; private val fade = Glide { invalidate() }
    private val hold = Runnable { holding() }

    /** Handles a swipe to the left. Return true to use it. */
    protected open fun aside(dx: Float): Boolean = false
    protected open fun asideEnd(vx: Float) {}

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.rawX; val y = e.rawY
        val raw = MotionEvent.obtain(e).apply { offsetLocation(x - e.x, y - e.y) }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(raw); raw.recycle()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = x; y0 = y; last = y; p0 = panel.at
                way = if (scroll.moving) 1 else if (y > EDGE) 4 else if (x < panel.at) 6 else 0
                dragging = way == 1; scroll.grab(); panel.stop()
                val r = if (way == 0) rowAt(x, y) else null
                pressedCell = r?.let { cellAt(it, x) }
                pressed = if (pressedCell == null) r?.key else null; pressedRow = r?.key; pressedAt = SystemClock.uptimeMillis()
                if (at != On.NONE) { at = On.NONE; foot.light(-1); pick?.light(-1) }
                if (r != null && picking == null && (pressedCell?.held != null || r.acts().isNotEmpty())) postDelayed(hold, 500)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (way == 0) {
                    val dx = x - x0; val dy = y - y0
                    if (abs(dy) > SLOP && abs(dy) > abs(dx) && panel.at == 0f) { way = 1; last = y0 }
                    else if (abs(dx) > SLOP && abs(dx) > abs(dy)) {
                        way = if (dx < 0 && panel.at == 0f) (if (aside(dx)) 3 else 4) else if (entries().isNotEmpty()) 2 else 4; x0 = x
                    }
                    if (way != 0) { dragging = way == 1; release() }
                }
                when (way) {
                    1 -> { scroll.drag(y - last); last = y; moved(); invalidate() }
                    2 -> panel.set((p0 + x - x0).coerceIn(0f, OPEN))
                    3 -> aside(x - x0)
                    5 -> pages.menu.finger(x, y)
                    6 -> { val l = entries().size * (88f * Type.k); panelScroll = (panelScroll + last - y).coerceIn(0f, max(0f, l - (H - BAR))); last = y; invalidate() }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                speed.computeCurrentVelocity(1000)
                val vx = speed.xVelocity; val vy = speed.yVelocity
                dragging = false
                when (way) {
                    0, 4, 6 -> { val a = pressedCell; val was = way; release(); if (e.actionMasked == MotionEvent.ACTION_UP && abs(x - x0) < 20 && abs(y - y0) < 20) { if (a != null) a.run() else if (was == 6 && panelLit < 0) entryAt(y)?.let { it.go(); if (it.ticked == null) slide(0f) else invalidate() } else tap(x, y) } }
                    1 -> { scroll.release(-vy, System.nanoTime()); released(); invalidate() }
                    2 -> { val d = panel.at; slide(when { vx > 400 -> OPEN; vx < -400 -> 0f; d < 48 -> 0f; d < 192 -> ICONS; else -> OPEN }) }
                    3 -> asideEnd(vx)
                    5 -> pages.menu.let()
                }
            }
        }
        return true
    }
    /** Called while the list is dragged and when it is let go. */
    protected open fun moved() {}
    protected open fun released() {}

    private fun release() { removeCallbacks(hold); if (pressed != null && SystemClock.uptimeMillis() - pressedAt > 100) { faded = pressed; fade.set(1f); fade.go(0f, 300f) }; pressed = null; pressedCell = null; invalidate() }

    private fun holding() {
        val r = rows.firstOrNull { it.key == pressedRow } ?: return
        val what = pressedCell?.held?.invoke() ?: if (r.acts().isEmpty()) return else Held(r.name, r.about, r.acts())
        way = 5; pressed = null; heldCell = pressedCell?.takeIf { it.held != null }; pressedCell = null; if (heldCell == null) held = r.key
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        pages.menu.closed = { held = null; heldCell = null; invalidate() }
        pages.menu.hold(what, acts())
        invalidate()
    }

    protected fun rowAt(x: Float, y: Float): Row? {
        if (x < panel.at || y < top || y > foots || panel.at > ICONS) return null
        val b = y - top - drop + scroll.at
        return rows.indices.firstOrNull { b >= tops[it] && b < tops[it] + rows[it].tall }?.let { rows[it] }
    }
    private fun cellAt(r: Row, x: Float): Act? = if (picking != null && !r.grid) null else r.cellAt(x - panel.at)

    protected open fun tap(x: Float, y: Float) {
        if (panel.at > ICONS) { slide(0f); return }
        if (searching) { if (y < top) { if (x > 603f) search(false) else if (x < 70f && entries().isNotEmpty()) slide(OPEN); return } }
        else if (y < top) { if (y > BAR) { if (corner != null && x > 603f) corner!!.run() else if (unfolds) unfold() }; return }
        rowAt(x, y)?.let(::hit)
    }
    protected open fun hit(r: Row) { if (picking != null) { if (r.ticks) tick(r.key) } else r.open() }

    // ---- Multiple selection

    val choosing get() = picking != null
    private var picking: String? = null
    val selecting get() = picking != null
    private val ticks = LinkedHashSet<String>()
    private val slid = HashMap<String, Glide>()
    private var pick: Foot? = null
    private val rise = Glide(0f) { pick?.translationY = (1 - riseAt) * 96f; foot.alpha = 1 - riseAt }
    private val riseAt: Float get() = rise.at

    fun selectMore(from: String?) {
        if (picking != null) return
        picking = "on"
        val f = pick ?: Foot(context).also { it.dark = true; it.onDots = { pages.menu() }; pick = it; addView(it, LayoutParams(W.toInt(), Foot.TALL).apply { topMargin = (H - Foot.TALL).toInt() }) }
        f.visibility = VISIBLE; f.translationY = 96f
        from?.let(::tick); picks(); rise.go(1f, 230f)
    }
    override fun chosen() = if (picking == null) null else Held(if (ticks.isEmpty()) "No items selected" else if (ticks.size == 1) "1 item selected" else "${ticks.size} items selected", "", picked(ticks.toSet()).map(::ends))
    private fun ends(a: Act) = Act(a.name, a.icon, a.letter, a.on, a.last) { a.run(); selectNone() }
    private fun picks() = pick?.set { row = listOf(Act("Cancel", "cancel") { selectNone() }) + picked(ticks.toSet()).filter { !it.last }.take(2).map(::ends); dots = true; start = Foot.Start.NONE }
    fun selectNone() {
        if (picking == null) return
        picking = null; ticks.toList().forEach { slid[it]?.go(0f, 150f) }; ticks.clear()
        rise.go(0f, 150f) { pick?.visibility = GONE; slid.clear() }
        invalidate()
    }
    /** Whether an item is selected, and whether any is. */
    fun ticked(key: String) = key in ticks
    val ticking get() = ticks.isNotEmpty()
    fun tick(key: String) {
        val on = ticks.add(key); if (!on) ticks.remove(key)
        slid.getOrPut(key) { Glide { invalidate() } }.go(if (on) 1f else 0f, 150f); picks()
    }

    /** Animates a row shrinking upward, then calls [then]. */
    private val leaving = HashMap<String, Glide>()
    fun fold(key: String, then: () -> Unit) {
        val g = Glide(1f) { invalidate() }; leaving[key] = g
        g.go(0f, 200f, ease = Glide::outQuart) { then(); postDelayed({ leaving.remove(key) }, 400) }
    }

    // ---- Search

    /** The search field's x, y, width and height, and whether the bottom bar stays visible. */
    protected open val place get() = if (entries().isEmpty()) intArrayOf(28, 52, 546, 56) else intArrayOf(94, 52, 480, 56)
    protected open val footStays get() = false
    protected open val hint = "Search"
    protected var field: Field? = null
    val searching get() = field != null
    val words get() = field?.text?.toString()?.trim().orEmpty()
    fun search(on: Boolean, start: String = "") {
        if (on == searching) return
        if (on) {
            val f = Field(context, hint) { scroll.to(0f); searched(it.trim()) }
            f.enter = { at = On.LIST; rows.firstOrNull { it.lights }?.let { light(it.key) }; pages.requestFocus(); true }
            // No suggestions in search, as in BlackBerry 10. The typed text is searched as is.
            f.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            f.way = { code -> when (code) {
                KeyEvent.KEYCODE_DPAD_DOWN -> { pages.requestFocus(); at = On.NONE; move(1); if (at == On.NONE) f.requestFocus(); true }
                KeyEvent.KEYCODE_DPAD_LEFT -> if (footStays || entries().isEmpty()) false else { atSearch(0); true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (footStays) false else { atSearch(1); true }
                else -> false
            } }
            field = f; if (!footStays) foot.visibility = INVISIBLE
            put(f, place[0], place[1], place[2], place[3]); f.requestFocus()
            if (start.isNotEmpty()) f.append(start)
            searched(start)
        } else { if (at == On.HEAD) at = On.NONE; removeView(field); field = null; foot.visibility = VISIBLE; pages.requestFocus(); pages.hideKeys(); searched("") }
        scroll.to(0f); lift(lift); invalidate()
    }

    /** Moves focus from the search field to a button beside it. */
    private fun atSearch(n: Int) { at = On.HEAD; headAt = n; pages.requestFocus(); invalidate() }

    override fun restyle() { super.restyle(); field?.restyle() }
    override fun left() { release() }

    override fun back(): Boolean {
        when {
            picking != null -> selectNone()
            unfolded -> unfold()
            panel.to > 0f -> slide(0f)
            searching -> search(false)
            else -> return false
        }
        return true
    }

    // ---- Trackpad and keys

    protected enum class On { NONE, HEAD, LIST, FOOT }
    protected var at = On.NONE
    protected var headAt = 0
    private var clicked = 0L

    fun light(key: String?) {
        lit = key; at = if (key == null) { cell = -1; On.NONE } else On.LIST
        val n = rows.indexOfFirst { it.key == key }
        if (n >= 0) {
            if (rows[n].kind != kindLit) { kindLit = rows[n].kind; cell = rows[n].start }
            val view = foots - top; val y = tops[n]
            val under = if (n > 0 && !rows[n - 1].lights) rows[n - 1].tall else rows.firstOrNull { !it.lights }?.tall ?: 0f
            if (rows.take(n).none { it.lights }) scroll.to(0f) else if (y - under < scroll.at) scroll.to(y - under) else if (y + rows[n].tall > scroll.at + view) scroll.to(y + rows[n].tall - view)
        }
        invalidate()
    }

    override fun litActs(): Held? = litCell?.held?.let { return it() } ?: litRow?.let { Held(it.name, it.about, it.acts()) }
    protected val litRow get() = rows.firstOrNull { at == On.LIST && it.key == lit }

    private fun move(by: Int) {
        val list = rows.filter { it.lights }
        if (list.isEmpty()) { if (by > 0) toFoot() else toHead(); return }
        val n = list.indexOfFirst { it.key == lit }
        val to = when {
            at != On.LIST || n < 0 -> rows.indices.firstOrNull { rows[it].lights && tops[it] + rows[it].tall / 2 > scroll.at }?.let { list.indexOf(rows[it]) } ?: 0
            else -> n + by
        }
        if (to < 0) toHead() else if (to >= list.size) toFoot() else light(list[to].key)
    }
    fun toTabs() = toFoot()
    /** Clicks the focused row or cell. */
    fun press() { if (at == On.LIST) litCell?.run?.invoke() ?: litRow?.let(::hit) }
    /** Scrolls just far enough to show the whole row. */
    protected fun reveal(key: String) {
        val n = rows.indexOfFirst { it.key == key }; if (n < 0) return
        val low = tops[n] + rows[n].tall - (foots - top); if (low > scroll.at) { scroll.glide(low); invalidate() }
    }
    protected open fun toFoot() { if ((!searching || footStays) && (pick?.takeIf { selecting } ?: foot).enter()) { at = On.FOOT; invalidate() } }
    protected open fun toHead() {
        if (searching) { at = On.NONE; field!!.requestFocus(); invalidate(); return }
        if (unfolds || corner != null) { at = On.HEAD; headAt = if (unfolds) 0 else 1; invalidate() }
    }

    override fun key(code: Int, e: KeyEvent): Boolean {
        if (panel.to >= OPEN) return panelKey(code)
        val bar = pick?.takeIf { selecting } ?: foot
        // In a grid, the first move to any side brings the focus.
        if (at == On.NONE && (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_DPAD_RIGHT) && rows.any { it.grid }) { move(1); return true }
        when (code) {
            KeyEvent.KEYCODE_DPAD_DOWN -> when (at) { On.FOOT -> {}; On.HEAD -> { at = On.NONE; move(1) }; else -> { if (searching) pages.requestFocus(); move(1) } }
            KeyEvent.KEYCODE_DPAD_UP -> if (at == On.FOOT) { bar.light(-1); at = On.LIST; rows.lastOrNull { it.lights && tops[rows.indexOf(it)] < scroll.at + foots - top }?.let { light(it.key) } ?: toHead() } else if (at != On.HEAD) move(-1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (searching && at == On.HEAD) { if ((code == KeyEvent.KEYCODE_DPAD_LEFT) == (headAt == 1)) toHead() } else if (code == KeyEvent.KEYCODE_DPAD_LEFT) when (at) { On.FOOT -> bar.step(-1); On.HEAD -> if (unfolds) { headAt = 0; invalidate() }; else -> { val r = litRow?.takeIf { picking == null || it.grid } ?: return false; val least = if (r.left != null) LEFT else if (r.whole) -1 else 0; if (cell <= least) return false; cell--; invalidate() } }
            else when (at) { On.FOOT -> bar.step(1); On.HEAD -> if (corner != null) { headAt = 1; invalidate() }; else -> { val n = litRow?.takeIf { picking == null || it.grid }?.cells?.size ?: 0; if (n == 0) return false; cell = minOf(cell + 1, n - 1); invalidate() } }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (at == On.NONE) return false
                if (e.repeatCount == 0) clicked = e.eventTime
                else if (clicked > 0 && at == On.LIST) { clicked = 0; litActs()?.takeIf { it.acts.isNotEmpty() && !selecting }?.let { pages.menu.open(it, acts()) } }
            }
            // Typed letters go to the search field.
            else -> if (searching) { if (e.unicodeChar < 32) return false; at = On.NONE; field!!.requestFocus(); return field!!.dispatchKeyEvent(e) } else if (e.repeatCount == 0) return letter(code, e) else return false
        }
        return true
    }

    override fun keyUp(code: Int, e: KeyEvent): Boolean {
        if (code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER || clicked == 0L) return false
        clicked = 0
        when (at) {
            On.LIST -> press()
            On.FOOT -> (pick?.takeIf { selecting } ?: foot).click()
            On.HEAD -> if (searching) { if (headAt == 0) { slide(OPEN); panelLit = 0 } else search(false) } else if (headAt == 1) corner?.run() else unfold()
            On.NONE -> return false
        }
        return true
    }

    private fun panelKey(code: Int): Boolean {
        val l = entries()
        if (panelLit < 0) panelLit = l.indexOfFirst { it.key == entry }.coerceAtLeast(0)
        when (code) {
            KeyEvent.KEYCODE_DPAD_DOWN -> panelLit = minOf(l.size - 1, panelLit + 1)
            KeyEvent.KEYCODE_DPAD_UP -> panelLit = max(0, panelLit - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> slide(0f)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> l.getOrNull(panelLit)?.let { it.go(); if (it.ticked == null) slide(0f) }
            else -> return false
        }
        val tall = 88f * Type.k; val y = panelLit * tall
        if (l.size * tall > H - BAR) panelScroll = panelScroll.coerceIn(max(0f, y + tall - (H - BAR)), y)
        invalidate(); return true
    }

    /** Shortcuts: T top, B bottom, N next header, P previous header, S search, Space scrolls a screen. */
    protected open fun letter(code: Int, e: KeyEvent): Boolean {
        val list = rows.filter { it.lights }
        when (code) {
            KeyEvent.KEYCODE_T -> list.firstOrNull()?.let { light(it.key) }
            KeyEvent.KEYCODE_B -> list.lastOrNull()?.let { light(it.key) }
            KeyEvent.KEYCODE_S -> if (searches) { pages.post { search(true) } } else return false
            KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_P -> {
                val here = rows.indexOfFirst { it.key == lit }.takeIf { it >= 0 } ?: rows.indices.firstOrNull { tops[it] >= scroll.at } ?: return true
                val bands = rows.indices.filter { !rows[it].lights }
                val to = if (code == KeyEvent.KEYCODE_N) bands.firstOrNull { it > here } else bands.lastOrNull { it < here - 1 }
                if (to != null) rows.getOrNull(to + 1)?.let { light(it.key) }
            }
            KeyEvent.KEYCODE_SPACE -> { val view = foots - top - 40f; scroll.to(scroll.at + if (e.isShiftPressed) -view else view); lit = null; invalidate() }
            KeyEvent.KEYCODE_DEL -> litRow?.acts()?.firstOrNull { it.letter == "Del" && it.on }?.run?.invoke() ?: return false
            else -> {
                val ch = e.unicodeChar.toChar().uppercase()
                val a = litRow?.acts()?.firstOrNull { it.letter == ch && it.on } ?: acts().firstOrNull { it.letter == ch && it.on } ?: return false
                a.run()
            }
        }
        return true
    }

    protected companion object { private const val LEFT = -2; const val ICONS = 96f; const val OPEN = 488f; const val SLOP = 12f; const val EDGE = 690f }
}
