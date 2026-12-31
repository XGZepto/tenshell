package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.widget.FrameLayout
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A focusable and touchable area in a form, either a text field or a button.
 * [finger]: touch only. [pad]: space kept free at a field's right. [held]: the long press menu.
 */
class Stop(val x0: Float, val x1: Float, val y0: Float, val y1: Float, val field: Field? = null, val key: Any = Unit, val pad: Float = 60f, val held: (() -> Held)? = null, val finger: Boolean = false, val run: () -> Unit = {})

/** One full width section of a form. */
abstract class Part {
    lateinit var form: FormPage
    /** True once it belongs to a form. */
    protected val placed get() = this::form.isInitialized
    var y = 0f; internal set
    abstract val tall: Float
    abstract fun draw(c: Canvas, y: Float)
    /** Touch areas, with y measured from the top of this part. */
    open val stops: List<Stop> get() = emptyList()
    /** Return true to handle a vertical drag that starts here. */
    open fun grab(x: Float, y: Float) = false
    open fun drag(by: Float) {}
    open fun let(speed: Float) {}
    /** Handles a key while [stop] has focus. */
    open fun key(code: Int, stop: Stop) = false
    open fun step(now: Long) = false
    /** Called on Enter in one of its fields. Return true to stop further handling. */
    open fun enter(f: Field) = false
    /** Called when one of its fields gains or loses focus. */
    open fun turned(f: Field, has: Boolean) {}
}

/**
 * BlackBerry 10 form page with Cancel, title and Save at the top, and fields and buttons below.
 * The trackpad moves between fields, and from the end of a field to the item beside it.
 */
abstract class FormPage(context: Context) : Page(context) {
    abstract val name: String
    /** True when enough is filled in to save. */
    protected open val ready get() = true
    protected open val accept = "Save"
    protected abstract fun save()
    /** True when there are unsaved changes. */
    protected open val changed get() = false
    val parts = ArrayList<Part>()
    val paint get() = fill
    private val scroll = Scroll()
    private val button = Look.text(28f, Look.semibold, 0, Paint.Align.CENTER)

    private enum class On { NONE, HEAD, FORM, FOOT }
    private var on = On.NONE
    private var headAt = 0
    private var litKey: Any? = null
    private var pressed: Any? = null; private var pressedAt = 0L

    /** Holds the text fields, which scroll with the page. */
    private val sheet = object : FrameLayout(context) {
        override fun onSizeChanged(w: Int, h: Int, a: Int, b: Int) { clipBounds = android.graphics.Rect(0, 0, w, h) }
        override fun onInterceptTouchEvent(e: MotionEvent) = watch(e)
        override fun onTouchEvent(e: MotionEvent) = finger(e)
        override fun requestChildRectangleOnScreen(child: View, r: android.graphics.Rect, now: Boolean) = false
    }
    /** The bottom of the scrolling area. */
    protected open val bottomEdge get() = FOOT - lift
    /** When set, only this part is shown, for example to list lookup results. */
    var solo: Part? = null
        set(p) { if (field !== p) { field = p; scroll.to(0f); arrange() } }
    private val live get() = solo?.let { listOf(it) } ?: parts
    /** Draws the area below the last part. */
    protected open fun ground(c: Canvas, y: Float) {}
    init { put(sheet, 0, TOP.toInt(), W.toInt(), (FOOT - TOP).toInt()) }

    /** Lays out the parts again. Call when one is added, removed or resized. */
    fun arrange() {
        var at = 0f
        val there = HashSet<View>()
        for (p in live) {
            p.form = this; p.y = at
            for (s in p.stops) s.field?.let { f ->
                there += f
                val wide = (s.x1 - s.x0 - s.pad).roundToInt(); val left = (s.x0 + 15f).roundToInt(); val tall = (s.y1 - s.y0).roundToInt()
                if (f.parent == null) sheet.addView(f, FrameLayout.LayoutParams(wide, tall).apply { leftMargin = left })
                else (f.layoutParams as FrameLayout.LayoutParams).let { l -> if (l.width != wide || l.leftMargin != left || l.height != tall) { l.width = wide; l.leftMargin = left; l.height = tall; f.requestLayout() } }
                f.translationY = at + s.y0 + 1f - scroll.at
                if (!f.wired) wire(p, f)
            }
            at += p.tall
        }
        for (i in sheet.childCount - 1 downTo 0) sheet.getChildAt(i).let { if (it !in there) sheet.removeView(it) }
        scroll.end = max(0f, at + 16f - (bottomEdge - TOP))
        if (scroll.at > scroll.end && !drags) scroll.to(scroll.end)
        place(); invalidate()
    }
    private fun wire(p: Part, f: Field) {
        f.wired = true
        f.way = { code -> go(code); true }
        f.enter = { if (p.enter(f)) true else if (f.maxLines == 1) { val l = all(); val n = l.indexOfFirst { it.second.field === f }; l.drop(n + 1).firstOrNull { it.second.field != null }?.let { stand(it.first, it.second) } ?: go(KeyEvent.KEYCODE_DPAD_DOWN); true } else false }
        f.setOnFocusChangeListener { _, has -> p.turned(f, has); if (has) { on = On.NONE; foot.light(-1); all().firstOrNull { it.second.field === f }?.let { see(it.first, it.second) } }; invalidate() }
    }
    private fun place() { for (p in live) for (s in p.stops) s.field?.translationY = p.y + s.y0 + 1f - scroll.at }

    private fun all() = live.flatMap { p -> p.stops.filter { !it.finger }.map { p to it } }
    private val lit: Pair<Part, Stop>? get() = if (on == On.FORM) all().firstOrNull { it.second.key == litKey } else null
    fun lights(key: Any) = on == On.FORM && litKey == key
    fun presses(key: Any) = pressed == key && (SystemClock.uptimeMillis() - pressedAt >= 100 || run { postInvalidateDelayed(100); false })
    /** Focuses the item with [key], or its text field. */
    fun stand(key: Any) { val (p, s) = all().firstOrNull { it.second.key == key || it.second.field === key } ?: return; stand(p, s) }
    private fun stand(p: Part, s: Stop) {
        foot.light(-1)
        if (s.field != null) { on = On.NONE; s.field.requestFocus() } else { on = On.FORM; litKey = s.key; pages.requestFocus() }
        see(p, s); invalidate()
    }
    /** Scrolls to keep the cursor's line visible. */
    fun follow(f: Field) = post { if (f.isFocused) all().firstOrNull { it.second.field === f }?.let { see(it.first, it.second) } }
    private fun see(p: Part, s: Stop) {
        val f = s.field; val l = f?.layout
        if (f != null && l != null && f.maxLines > 1 && f.selectionStart >= 0) {
            val n = l.getLineForOffset(f.selectionEnd); val at = p.y + s.y0 + f.paddingTop; val view = bottomEdge - TOP; val y0 = at + l.getLineTop(n) - 24f; val y1 = at + l.getLineBottom(n) + 20f
            val to = if (y0 < scroll.at) max(0f, if (n == 0) p.y + s.y0 else y0) else if (y1 > scroll.at + view) y1 - view else return
            scroll.glide(to); invalidate(); return
        }
        val y0 = p.y + s.y0 - 56f; val y1 = p.y + s.y1 + 12f; val view = bottomEdge - TOP
        val to = if (y0 < scroll.at) y0 else if (y1 > scroll.at + view) y1 - view else return
        scroll.glide(to); invalidate()
    }
    /** Focuses [key] without scrolling. */
    fun pagesFocus(key: Any) { on = On.FORM; litKey = key; pages.requestFocus(); invalidate() }
    fun reveal(p: Part) { val view = bottomEdge - TOP; val low = p.y + p.tall + 12f - view; val to = if (p.y - 8f < scroll.at) p.y - 8f else if (low > scroll.at) minOf(low, p.y - 8f) else return; scroll.glide(to); invalidate() }

    // ---- Drawing

    override fun onDraw(c: Canvas) {
        val now = dev.tenshell.system.Below.frame()
        fill.color = colors.surface; c.drawRect(0f, 0f, W, H, fill)
        var more = scroll.step(now); place()
        c.save(); c.clipRect(0f, TOP, W, bottomEdge)
        ground(c, TOP + (live.lastOrNull()?.let { it.y + it.tall } ?: 0f) - scroll.at)
        for (p in live) { val y = TOP + p.y - scroll.at; if (y < bottomEdge && y + p.tall > TOP) p.draw(c, y); more = p.step(now) || more }
        c.restore()
        head(c)
        if (more) postInvalidateOnAnimation()
    }
    private fun head(c: Canvas) {
        super.head(c, TOP)
        val lamp = on == On.HEAD
        for (n in 0..if (accept.isEmpty()) 0 else 1) {
            val x0 = if (n == 0) 0f else 600f; val x1 = if (n == 0) 120f else W; val able = n == 0 || ready
            if (lamp && headAt == n) { fill.color = Look.FOCUS; c.drawRect(x0, BAR, x1, 116f, fill) } else if (presses("head$n")) { fill.color = press; c.drawRect(x0, BAR, x1, 116f, fill) }
            button.color = Look.fade(if (lamp && headAt == n) Color.WHITE else Look.ACCENT, if (able) 1f else .4f)
            c.drawText(if (n == 0) "Cancel" else accept, if (n == 0) 60f else 658f, 90f, button)
            fill.color = colors.bandRule; c.drawRect(if (n == 0) 119f else 600f, 52f, if (n == 0) 120f else 601f, 105f, fill)
        }
        big.color = colors.text; big.typeface = Look.semibold; big.textAlign = Paint.Align.CENTER
        val t = Look.short(name, big, 460f); c.drawText(t, 0, t.length, 360f, 94f, big)
    }
    val press get() = if (colors.bright) 0x1A000000 else 0x26FFFFFF

    /** Draws the background of an input area. */
    fun well(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) { fill.color = if (colors.bright) 0xFFF4F4F4.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(x0, y0, x1, y1, fill) }
    /** Draws a button background, gray or in the accent color. */
    fun plate(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, key: Any, open: Boolean = false) {
        val bright = colors.bright; val lit = lights(key)
        val (a, b) = if (lit) Look.FOCUS to Look.FOCUS else if (open) 0xFF0091CB.toInt() to 0xFF007FB1.toInt() else if (bright) 0xFFEFEFEF.toInt() to 0xFFE4E4E4.toInt() else 0xFF323232.toInt() to 0xFF282828.toInt()
        ramp.shader = LinearGradient(0f, y0, 0f, y1, a, b, Shader.TileMode.CLAMP); c.drawRoundRect(x0, y0, x1, y1, 3f, 3f, ramp)
        if (presses(key)) { fill.color = press; c.drawRoundRect(x0, y0, x1, y1, 3f, 3f, fill) }
    }
    private val ramp = Paint(Paint.ANTI_ALIAS_FLAG)

    // ---- Touch

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var last = 0f
    private var drags = false; private var not = false; private var by: Part? = null; private var mine: Part? = null
    private fun take(e: MotionEvent) { last = e.rawY; by = mine; drags = by == null }
    private fun partAt(y: Float) = live.firstOrNull { val t = it.y - scroll.at; y >= t && y < t + it.tall }

    private fun watch(e: MotionEvent): Boolean {
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; last = y0; drags = scroll.moving; not = false; scroll.grab(); by = null; mine = partAt(e.y)?.takeIf { it.grab(e.x, e.y - it.y + scroll.at) }; if (drags || clearAt(e.x, e.y) != null) return true }
            MotionEvent.ACTION_MOVE -> { val dy = e.rawY - y0; if (!not && abs(e.rawX - x0) > 12 && abs(e.rawX - x0) > abs(dy)) not = true; if (!not && abs(dy) > 12) { take(e); return true } }
        }
        return false
    }
    private var hit: Stop? = null
    private var menus = false
    private val hold = Runnable { val h = hit?.held?.invoke() ?: return@Runnable; menus = true; hit = null; pressed = null; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); pages.menu.hold(h, acts()); invalidate() }
    /** The field whose clear button is at this point, if any. */
    private fun clearAt(x: Float, y: Float): Field? { val f = sheet.findFocus() as? Field ?: return null; if (f.text.isEmpty()) return null; val s = all().firstOrNull { it.second.field === f && it.second.pad == 60f } ?: return null; val t = s.first.y + s.second.y0 - scroll.at; return f.takeIf { x in s.second.x1 - 60f..s.second.x1 && y in t..t + 56f } }
    fun clears(f: Field) = f.isFocused && f.text.isNotEmpty()
    private fun finger(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN) track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (!drags && clearAt(e.x, e.y)?.let { f -> hit = Stop(0f, 0f, 0f, 0f, key = f) { f.setText("") }; true } == true) {} else if (!drags && by == null) {
                val p = partAt(e.y); val y = e.y - (p?.y ?: 0f) + scroll.at
                hit = p?.stops?.firstOrNull { e.x >= it.x0 && e.x < it.x1 && y >= it.y0 && y < it.y1 }
                pressed = hit?.takeIf { it.field == null }?.key; pressedAt = SystemClock.uptimeMillis(); if (hit?.held != null) postDelayed(hold, 500)
                if (on != On.NONE) { on = On.NONE; foot.light(-1) }; invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - last
                if (menus) { pages.menu.finger(e.rawX, e.rawY); return true }
                if (by != null) { by!!.drag(dy); last = e.rawY }
                else if (drags) { scroll.drag(dy); last = e.rawY; pressed = null; hit = null }
                else if (abs(e.rawY - y0) > 12) { take(e); pressed = null; hit = null }
                else if (abs(e.rawX - x0) > 24) { pressed = null; hit = null }
                if (hit == null) removeCallbacks(hold)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold); if (menus) { menus = false; pages.menu.let(); return true }
                speed.computeCurrentVelocity(1000); val v = speed.yVelocity
                val h = hit; hit = null; pressed = null
                if (by != null) { by!!.let(v); by = null } else if (drags) { drags = false; scroll.release(-v, System.nanoTime()) }
                else if (e.actionMasked == MotionEvent.ACTION_UP && h != null) if (h.field != null) { h.field.requestFocus() } else h.run()
                invalidate()
            }
        }
        return true
    }
    private fun track(e: MotionEvent) { if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear(); val raw = MotionEvent.obtain(e).apply { offsetLocation(e.rawX - e.x, e.rawY - e.y) }; speed.addMovement(raw); raw.recycle() }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val n = if (e.y in BAR..TOP) { if (e.x < 120f) 0 else if (e.x >= 600f) 1 else -1 } else -1
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = if (n >= 0) "head$n" else null; pressedAt = SystemClock.uptimeMillis(); on = On.NONE }
            MotionEvent.ACTION_MOVE -> if (pressed != "head$n") pressed = null
            MotionEvent.ACTION_UP -> { val p = pressed; pressed = null; if (p == "head0") cancel() else if (p == "head1" && ready) save() }
            MotionEvent.ACTION_CANCEL -> pressed = null
        }
        invalidate(); return true
    }

    // ---- Trackpad and keys

    /** Moves focus to the next item in the arrow key's direction. */
    private fun go(code: Int) {
        val l = all(); val f = sheet.findFocus()
        val here = lit ?: l.firstOrNull { it.second.field != null && it.second.field === f }
        if (here == null) { (if (code == KeyEvent.KEYCODE_DPAD_UP) null else l.firstOrNull { it.first.y + it.second.y1 > scroll.at })?.let { stand(it.first, it.second) } ?: toHead(); return }
        val (p, s) = here; val y = p.y + (s.y0 + s.y1) / 2
        fun mid(o: Pair<Part, Stop>) = o.first.y + (o.second.y0 + o.second.y1) / 2
        fun gap(o: Pair<Part, Stop>) = if (o.second.x1 > s.x0 && o.second.x0 < s.x1) 0f else abs(o.second.x0 - s.x0)
        val to = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> l.filter { abs(mid(it) - y) < 28 && it.second.x1 <= s.x0 }.maxByOrNull { it.second.x0 }
            KeyEvent.KEYCODE_DPAD_RIGHT -> l.filter { abs(mid(it) - y) < 28 && it.second.x0 >= s.x1 }.minByOrNull { it.second.x0 }
            KeyEvent.KEYCODE_DPAD_UP -> l.filter { mid(it) < y - 28 }.let { u -> u.maxOfOrNull(::mid)?.let { m -> u.filter { mid(it) > m - 28 }.minByOrNull(::gap) } }
            else -> l.filter { mid(it) > y + 28 }.let { u -> u.minOfOrNull(::mid)?.let { m -> u.filter { mid(it) < m + 28 }.minByOrNull(::gap) } }
        }
        if (to != null) stand(to.first, to.second)
        else if (code == KeyEvent.KEYCODE_DPAD_UP) toHead()
        else if (code == KeyEvent.KEYCODE_DPAD_DOWN && beneath()) rest()
        else if (code == KeyEvent.KEYCODE_DPAD_DOWN && foot.enter()) { on = On.FOOT; pages.requestFocus(); invalidate() }
    }
    /** Override if the page has its own content between the fields and the bottom bar. */
    protected open fun beneath() = false
    /** For content below the fields, moves focus up to the last field or down to the bottom bar. */
    protected fun upFrom() { all().lastOrNull()?.let { stand(it.first, it.second) } ?: toHead() }
    protected fun downFrom() { if (foot.enter()) { on = On.FOOT; pages.requestFocus(); invalidate() } }
    /** Removes focus from the form and the bottom bar. */
    protected fun rest() { on = On.NONE; foot.light(-1) }
    /** The menu of the focused item. */
    override fun litActs() = lit?.second?.held?.invoke()
    private fun toHead() { on = On.HEAD; headAt = if (ready) 1 else 0; pages.requestFocus(); invalidate() }

    override fun key(code: Int, e: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> when (on) {
                On.HEAD -> when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> headAt = 0; KeyEvent.KEYCODE_DPAD_RIGHT -> if (ready) headAt = 1; KeyEvent.KEYCODE_DPAD_DOWN -> { on = On.NONE; all().firstOrNull()?.let { stand(it.first, it.second) } } }
                On.FOOT -> when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> foot.step(-1); KeyEvent.KEYCODE_DPAD_RIGHT -> foot.step(1); KeyEvent.KEYCODE_DPAD_UP -> { foot.light(-1); if (beneath()) rest() else all().lastOrNull { it.first.y + it.second.y0 < scroll.at + bottomEdge - TOP }?.let { stand(it.first, it.second) } ?: toHead() } }
                else -> { val h = lit; if (h == null || !h.first.key(code, h.second)) go(code) }
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (on == On.NONE) return code == KeyEvent.KEYCODE_DPAD_CENTER; if (e.repeatCount == 0) when (on) { On.HEAD -> if (headAt == 0) cancel() else if (ready) save(); On.FOOT -> foot.click(); else -> lit?.second?.run?.invoke() } }
            KeyEvent.KEYCODE_DEL -> { val h = lit ?: return false; return h.first.key(code, h.second) }
            else -> { val h = lit ?: return false; val f = (h.first as? Line)?.field; if (f == null || e.unicodeChar < 32 || h.first.let { it is Line && it.open }) return false; stand(f); return f.dispatchKeyEvent(e) }
        }
        invalidate(); return true
    }

    override fun lift(px: Int) {
        super.lift(px); edge(); sheet.findFocus()?.let { f -> all().firstOrNull { it.second.field === f }?.let { see(it.first, it.second) } }
    }
    /** Call when [bottomEdge] changes. */
    protected fun edge() {
        sheet.layoutParams = (sheet.layoutParams as LayoutParams).apply { height = (bottomEdge - TOP).toInt() }
        arrange()
    }
    override fun lets(x: Float, y: Float) = false
    override fun restyle() { super.restyle(); for (p in parts) for (s in p.stops) s.field?.restyle(); arrange() }

    /** Closes without saving, and asks first if there are changes. */
    open fun cancel() { if (changed) pages.dialog.ask("Discard Changes", "Your changes will not be saved.", Act("Cancel") {}, Act("Discard") { pages.pop() }) else pages.pop() }
    /** Closes anything open inside the form. Returns true if it did. */
    protected open fun shut() = false
    override fun back(): Boolean { if (shut()) return true; if (changed) { cancel(); return true }; return false }
}

/** A text label above the item it names. */
class Words(private val words: String, private val soft: Boolean = false) : Part() {
    override val tall = 55f
    override fun draw(c: Canvas, y: Float) { ink.color = if (soft) form.colors.second else form.colors.text; c.drawText(words, 20f, y + 38f, ink) }
    private companion object { val ink = Look.text(31.7f, Look.regular, 0) }
}
class Gap(override val tall: Float) : Part() { override fun draw(c: Canvas, y: Float) {} }
class Rule : Part() { override val tall = 2f; override fun draw(c: Canvas, y: Float) { form.paint.color = form.colors.rule; c.drawRect(0f, y, 720f, y + 2f, form.paint) } }
class Title(private val words: String) : Part() {
    override val tall = 40f
    override fun draw(c: Canvas, y: Float) { ink.color = form.colors.second; c.drawText(words, 18f, y + 28f, ink); form.paint.color = form.colors.bandRule; c.drawRect(0f, y + 37f, 720f, y + 40f, form.paint) }
    private companion object { val ink = Look.text(24f, Look.semibold, 0) }
}

/** A full width button, with centered text or an icon and text. */
class Button(private val words: String, private val icon: String = "", private val left: Boolean = false, private val run: () -> Unit) : Part() {
    override val tall = 56f
    override val stops = listOf(Stop(20f, 700f, 0f, 56f, key = this) { run() })
    override fun draw(c: Canvas, y: Float) {
        form.plate(c, 20f, y, 700f, y + 56f, this); val on = if (form.lights(this)) Color.WHITE else form.colors.text
        ink.color = on; ink.textAlign = if (left) Paint.Align.LEFT else Paint.Align.CENTER
        if (icon.isNotEmpty()) Look.icon(c, icon, 48f, y + 28f, 40f, on)
        val t = Look.short(words, ink, 600f); c.drawText(t, 0, t.length, if (left) 80f else 360f, y + 37f, ink)
    }
    private companion object { val ink = Look.text(27.8f, Look.semibold, 0) }
}

/** A text field, optionally with a type button on its left that opens a list of types. */
class Line(val field: Field, private val kinds: List<String> = emptyList(), start: Int = 0, private val more: List<Field> = emptyList(), private val gap: Float = 0f, private val wide: Float = 56f, private val gone: ((Line) -> Unit)? = null, private val picked: (Line) -> Unit = {}) : Part() {
    var kind = start; private set
    private val drop: Glide = Glide { field.visibility = if (opens) View.INVISIBLE else View.VISIBLE; more.forEach { it.visibility = field.visibility }; form.arrange() }
    private val opens: Boolean get() = drop.at > 0f || drop.to > 0f
    val open get() = drop.to > 0f
    val written get() = field.text.isNotBlank() || more.any { it.text.isNotBlank() }
    private val shuts = gone != null
    /** The type list shows at most three rows and scrolls. */
    private val room = minOf(kinds.size, 3) * 80f
    private val slide = Scroll().apply { end = max(0f, kinds.size * 80f - room) }
    private val deep get() = wide + more.size * 56f
    override val tall get() = gap + deep + (56f + room - deep) * drop.at
    private val left = if (kinds.isEmpty()) 20f else 224f
    private val end get() = if (shuts && written) 648f else 700f
    override val stops: List<Stop> get() = if (opens) listOf(Stop(20f, 700f, 0f, 56f, key = this) { close() }) + kinds.indices.map { n -> Stop(20f, 700f, 56f + n * 80f - slide.at, 136f + n * 80f - slide.at, key = this to n) { pick(n) } }
        else listOfNotNull(if (kinds.isEmpty()) null else Stop(20f, 219f, 0f, 56f, key = this) { slide.to(kind * 80f); drop.go(1f, 150f) { form.reveal(this) }; form.pagesFocus(this to kind) }, Stop(left, end, 0f, wide, this.field, this.field)) +
            more.mapIndexed { n, f -> Stop(left, end, wide + n * 56f, wide + n * 56f + 56f, f, f) } + if (shuts && written) listOf(Stop(650f, 706f, 0f, 56f, key = this to "gone") { gone!!(this) }) else emptyList()
    fun close() { drop.go(0f, 150f) { form.stand(this) } }
    private fun pick(n: Int) { kind = n; picked(this); form.invalidate(); form.postDelayed({ close() }, 200) }
    override fun step(now: Long) = slide.step(now)
    override fun grab(x: Float, y: Float) = open && slide.end > 0f && y > 56f
    override fun drag(by: Float) { slide.drag(by); form.invalidate() }
    override fun let(speed: Float) { slide.release(-speed, System.nanoTime()); form.invalidate() }
    override fun key(code: Int, stop: Stop): Boolean {
        if (!open) return false
        val n = (stop.key as? Pair<*, *>)?.second as? Int ?: return false
        val to = when (code) { android.view.KeyEvent.KEYCODE_DPAD_UP -> n - 1; android.view.KeyEvent.KEYCODE_DPAD_DOWN -> n + 1; else -> return true }
        if (to in kinds.indices) { if (to * 80f < slide.at) slide.glide(to * 80f) else if (to * 80f + 80f > slide.at + room) slide.glide(to * 80f + 80f - room); form.pagesFocus(this to to) }
        return true
    }

    override fun draw(c: Canvas, y: Float) {
        if (opens) {
            c.save(); c.clipRect(0f, y, 720f, y + tall)
            for ((n, k) in kinds.withIndex()) {
                val t = y + 56f + n * 80f - slide.at; if (t > y + 56f + room) break; val key = this to n; val lit = form.lights(key); val on = n == kind
                form.paint.color = if (lit || on && kinds.indices.none { form.lights(this to it) }) Look.FOCUS else if (form.colors.bright) 0xFFF3F3F3.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(20f, t, 700f, t + 80f, form.paint)
                val white = form.paint.color == Look.FOCUS
                if (form.presses(key)) { form.paint.color = form.press; c.drawRect(20f, t, 700f, t + 80f, form.paint) }
                form.paint.color = form.colors.rule; c.drawRect(20f, t + 78f, 700f, t + 80f, form.paint)
                option.color = if (white) Color.WHITE else form.colors.text; c.drawText(k, 36f, t + 49f, option)
                if (on) Look.icon(c, "check-bold", 662f, t + 40f, 36f, if (white) Color.WHITE else Look.ACCENT)
            }
            form.plate(c, 20f, y, 700f, y + 56f, this, open = true); caret(c, 672f, y + 28f, Color.WHITE, 180f * drop.at)
            c.restore(); return
        }
        if (kinds.isNotEmpty()) {
            form.plate(c, 20f, y, 219f, y + 56f, this); val ink = if (form.lights(this)) Color.WHITE else form.colors.text
            what.color = ink; val t = Look.short(kinds[kind], what, 132f); c.drawText(t, 0, t.length, 163f, y + 38f, what); caret(c, 191f, y + 28f, ink, 0f)
        }
        form.well(c, left, y, end, y + deep)
        for ((n, f) in (listOf(this.field) + more).withIndex()) if (form.clears(f)) {
            val p = form.paint; val x = end - 28f; val m = y + 28f + if (n == 0) 0f else wide + (n - 1) * 56f; p.color = form.colors.text; p.style = Paint.Style.STROKE; p.strokeWidth = 2.6f; c.drawCircle(x, m, 14.5f, p)
            c.drawLine(x - 5.5f, m - 5.5f, x + 5.5f, m + 5.5f, p); c.drawLine(x + 5.5f, m - 5.5f, x - 5.5f, m + 5.5f, p); p.style = Paint.Style.FILL
        }
        if (shuts && written) cross(c, form, this to "gone", y + 28f)
    }
    private fun caret(c: Canvas, x: Float, y: Float, ink: Int, turn: Float) {
        val p = form.paint; c.save(); c.rotate(turn, x, y); p.color = ink; p.strokeWidth = 3f; p.strokeCap = Paint.Cap.ROUND; c.drawLine(x - 11f, y - 6f, x, y + 5f, p); c.drawLine(x, y + 5f, x + 11f, y - 6f, p); p.strokeCap = Paint.Cap.BUTT; c.restore()
    }
    companion object {
        private val what = Look.text(27.5f, Look.regular, 0, Paint.Align.RIGHT); private val option = Look.text(27.8f, Look.regular, 0)
        /** The round remove button for a line. */
        fun cross(c: Canvas, form: FormPage, key: Any, y: Float) {
            val p = form.paint; val bright = form.colors.bright; val lit = form.lights(key) || form.presses(key)
            p.color = if (lit) Look.FOCUS else if (bright) 0xFF262626.toInt() else 0xFFE6E6E6.toInt(); c.drawCircle(678f, y, 20f, p)
            p.color = if (lit || bright) Color.WHITE else Color.BLACK; p.strokeWidth = 5f; c.drawLine(671f, y - 7f, 685f, y + 7f, p); c.drawLine(685f, y - 7f, 671f, y + 7f, p)
        }
    }
}

/** A labelled date that opens three picker wheels below it. */
class Day(private val words: String, start: java.time.LocalDate?, private val gone: (Day) -> Unit) : Part() {
    var date: java.time.LocalDate = start ?: java.time.LocalDate.now(); private set
    private val drop: Glide = Glide { form.arrange() }
    val open get() = drop.to > 0f
    override val tall get() = 64f + 240f * drop.at
    override val stops: List<Stop> get() = listOf(Stop(20f, 648f, 0f, 56f, key = this) { if (open) close() else { drop.go(1f, 150f) { form.reveal(this) } } }, Stop(650f, 706f, 0f, 56f, key = this to "gone") { gone(this) }) +
        if (drop.at == 1f) (0..2).map { n -> Stop(20f + 209f * n, 229f + 209f * n, 136f, 216f, key = this to n) { inside = if (inside == n) -1 else n } } else emptyList()
    fun close() { inside = -1; drop.go(0f, 150f) }
    /** The wheel the trackpad is turning, or -1. */
    private var inside = -1
    private val wheels = Array(3) { Wheel() }
    private var held = 0
    private fun turned(n: Int, by: Int) { date = when (n) { 0 -> date.plusMonths(by.toLong()); 1 -> date.withDayOfMonth((date.dayOfMonth - 1 + by).mod(date.lengthOfMonth()) + 1); else -> date.plusYears(by.toLong()) } }

    override fun grab(x: Float, y: Float): Boolean { if (!open || y < 56f || x < 20f || x > 648f) return false; held = ((x - 20f) / 209f).toInt().coerceIn(0, 2); wheels[held].grab(); return true }
    override fun drag(by: Float) { wheels[held].drag(by) { turned(held, it) }; form.invalidate() }
    override fun let(speed: Float) { wheels[held].let(speed / 1000f); form.invalidate() }
    override fun step(now: Long): Boolean { var more = false; for ((n, w) in wheels.withIndex()) more = w.step(now) { turned(n, it) } || more; return more }
    override fun key(code: Int, stop: Stop): Boolean {
        val n = (stop.key as? Pair<*, *>)?.second as? Int ?: return false
        if (inside != n) return false
        when (code) {
            android.view.KeyEvent.KEYCODE_DPAD_UP -> wheels[n].by(-1); android.view.KeyEvent.KEYCODE_DPAD_DOWN -> wheels[n].by(1)
            android.view.KeyEvent.KEYCODE_DPAD_LEFT -> { inside = -1; return false }; android.view.KeyEvent.KEYCODE_DPAD_RIGHT -> { inside = -1; return false }
        }
        form.invalidate(); return true
    }

    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; val bright = form.colors.bright
        form.plate(c, 20f, y, 648f, y + 56f, this, drop.at > 0f)
        val ink = if (drop.at > 0f || form.lights(this)) Color.WHITE else form.colors.text
        name.color = ink; c.drawText(words, 36f, y + 37f, name)
        if (drop.at == 0f) { value.color = ink; c.drawText(date.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.SHORT)), 590f, y + 37f, value) }
        c.save(); c.rotate(180f * drop.at, 620f, y + 28f); p.color = ink; p.strokeWidth = 3f; p.strokeCap = Paint.Cap.ROUND; c.drawLine(609f, y + 22f, 620f, y + 33f, p); c.drawLine(620f, y + 33f, 631f, y + 22f, p); p.strokeCap = Paint.Cap.BUTT; c.restore()
        Line.cross(c, form, this to "gone", y + 28f)
        if (drop.at == 0f) return
        c.save(); c.clipRect(20f, y + 56f, 648f, y + 56f + 240f * drop.at)
        for (n in 0..2) {
            val x = 20f + 209f * n; val top = y + 56f; val w = wheels[n]; val inUse = inside == n || w.moving || form.lights(this to n)
            p.color = if (bright) 0xFFF3F3F3.toInt() else 0xFF191919.toInt(); c.drawRect(x, top, x + 209f, top + 240f, p)
            p.color = if (inUse) Look.FOCUS else if (bright) 0xFFFAFAFA.toInt() else 0xFF0F0F0F.toInt(); c.drawRect(x, top + 80f, x + 209f, top + 160f, p)
            for (i in -2..2) {
                val mid = top + 120f + i * 80f - w.at; if (mid < top - 40f || mid > top + 280f) continue
                val d = when (n) { 0 -> date.plusMonths(i.toLong()); 1 -> date.withDayOfMonth((date.dayOfMonth - 1 + i).mod(date.lengthOfMonth()) + 1); else -> date.plusYears(i.toLong()) }
                val on = mid > top + 80f && mid < top + 160f; val note = if (!on) "" else when (n) { 0 -> d.format(java.time.format.DateTimeFormatter.ofPattern("MMMM")); 1 -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEEE")); else -> "" }
                number.color = if (on && inUse) Color.WHITE else form.colors.text
                c.drawText("${when (n) { 0 -> d.monthValue; 1 -> d.dayOfMonth; else -> d.year }}", x + 104f, mid + if (note.isEmpty()) 10f else 0f, number)
                if (note.isNotEmpty()) { small.color = if (inUse) 0xD0FFFFFF.toInt() else form.colors.second; c.drawText(note, x + 104f, mid + 25f, small) }
            }
            if (n > 0) { p.color = form.colors.bandRule; for (r in 0..2) c.drawRect(x - 1f, top + r * 80f + 20f, x + 1f, top + r * 80f + 60f, p) }
        }
        p.color = Look.ACCENT; c.drawRect(20f, y + 134f, 648f, y + 136f, p); c.drawRect(20f, y + 216f, 648f, y + 218f, p)
        c.restore()
    }
    private companion object { val name = Look.text(27.5f, Look.semibold, 0); val value = Look.text(27.2f, Look.regular, 0, Paint.Align.RIGHT); val number = Look.text(28f, Look.regular, 0, Paint.Align.CENTER); val small = Look.text(19f, Look.regular, 0, Paint.Align.CENTER) }
}

/** BlackBerry 10 picker wheel. It follows the finger, spins on a fast flick and springs to a row. Rows are 80. */
class Wheel {
    /** Offset from the selected row, px. */
    var at = 0f; private set
    var moving = false; private set
    private var v = 0f; private var last = 0L; private var spring = false; private var goal = 0f
    fun grab() { moving = false; v = 0f }
    fun drag(by: Float, turned: (Int) -> Unit) { at -= by; wrap(turned) }
    private fun wrap(turned: (Int) -> Unit) { while (at > 40f) { at -= 80f; goal -= 80f; turned(1) }; while (at < -40f) { at += 80f; goal += 80f; turned(-1) } }
    /** [speed] is in px per ms. */
    fun let(speed: Float) { v = if (abs(speed) > 2.2f) -speed * .8f else 0f; spring = v == 0f; goal = 0f; moving = true; last = 0L }
    fun by(rows: Int) { goal = (if (moving && spring) goal else 0f) + rows * 80f; v = 0f; spring = true; moving = true; last = 0L }
    fun step(now: Long, turned: (Int) -> Unit): Boolean {
        if (!moving) return false
        val dt = if (last == 0L) 8f else ((now - last) / 1e6f).coerceIn(0f, 40f); last = now
        if (!spring) {
            val s = kotlin.math.sign(v); v -= s * (.00055f * abs(v) + .00075f) * dt; at += v * dt
            if (abs(v) < .2f || kotlin.math.sign(v) != s) { spring = true; goal = 0f }
        } else {
            val x = at - goal; val e = kotlin.math.exp(-W * dt); val b = v + W * x; at = goal + (x + b * dt) * e; v = (b - W * (x + b * dt)) * e
            if (abs(at - goal) < .5f && abs(v) < .01f) { at = goal; moving = false; v = 0f }
        }
        wrap(turned); return true
    }
    private companion object { const val W = .028f }
}
