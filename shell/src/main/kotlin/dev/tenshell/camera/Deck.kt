package dev.tenshell.camera

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import dev.tenshell.kit.Glide
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/** The controls over the viewfinder, laid out as on the Classic: one row at the bottom, and nothing else. */
internal class Deck(private val a: CameraActivity) : View(a) {
    enum class Key(val x: Float, val y: Float, val size: Float) { SHOT(0f, 624f, 96f), LEFT(160f, 600f, 80f), MAIN(288f, 568f, 144f), RIGHT(480f, 600f, 80f), MORE(624f, 624f, 96f); val cx get() = x + size / 2; val cy get() = y + size / 2 }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG); private val wire = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val words = Look.text(36f, Look.regular, 0xFFFAFAFA.toInt(), Paint.Align.CENTER); private val clock = Look.text(30f, Look.regular, Color.WHITE)
    private val digit = Look.text(150f, Look.regular, Color.WHITE, Paint.Align.CENTER)
    private val head = Look.text(30f, Look.semibold, Color.WHITE); private val line = Look.text(24f, Look.light, 0xFFD0D0D0.toInt())
    private val touch = Choices(context, a)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    init { isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false; isHapticFeedbackEnabled = true }

    // ---- Which controls there are

    private fun has(k: Key) = when {
        a.review != null -> k == Key.LEFT || k == Key.MAIN
        a.counting || veiled -> false
        a.filming -> when (k) { Key.LEFT -> a.lens.lit; Key.MAIN -> true; Key.RIGHT -> !a.card; else -> false }
        else -> when (k) { Key.SHOT -> a.card || a.last != null; Key.RIGHT -> !a.card; else -> true }
    }
    private fun icon(k: Key) = when {
        a.review != null -> if (k == Key.LEFT) "arrow-counter-clockwise" else "check"
        a.filming -> when (k) { Key.LEFT -> if (a.lens.torch) "lightning-fill" else "lightning"; Key.RIGHT -> "stop-fill"; else -> if (a.card) "stop-fill" else "camera" }
        else -> when (k) { Key.SHOT -> "caret-left"; Key.LEFT -> "camera-rotate"; Key.MAIN -> if (a.films) "video-camera" else if (a.wish.on(Wish.MODE)) "images" else "camera"; Key.RIGHT -> "video-camera"; Key.MORE -> "dots-three-vertical" }
    }
    private val marks get() = if (a.filming || a.review != null || a.counting || a.films) emptyList() else listOf(Wish.HDR, Wish.SCENE, Wish.FLASH, Wish.TIMER).filter { a.wish.on(it) && (it !== Wish.FLASH || a.lens.lit) }

    // ---- Animation

    /** How far the controls are shown. */
    private val seen = Glide(1f) { invalidate() }
    private val flash = Glide { invalidate() }
    private val grown = Glide(1f) { invalidate() }
    private val frame = Glide(1f) { invalidate() }
    private val veil = Glide { invalidate() }; private var still: Bitmap? = null; private var what = ""; private var sign = ""
    private val veiled get() = veil.to > 0f
    /** Fades in the picture when the camera starts. */
    private val dawn = Glide(1f) { invalidate() }

    fun shutter() { flash.go(.5f, 80f) { flash.go(0f, 80f) } }
    fun thumb() { grown.set(0f); grown.go(1f, 300f) }
    fun dark() { dawn.set(1f) }
    fun light() { if (dawn.at > 0f && dawn.to > 0f) dawn.go(0f, 400f, ease = Swipe::inOut); if (veiled) veil.go(0f, 200f) { still = null }; fade(true) }
    fun fade(on: Boolean) = seen.go(if (on) 1f else 0f, 200f)
    /** Covers the viewfinder with a still of itself while the camera changes something. */
    fun cover(b: Bitmap?, icon: String, title: String) { still = b; sign = icon; what = title; veil.go(1f, 200f) }

    // ---- The picture's place

    /** The visible part of the viewfinder, which changes with the ratio. */
    val window = RectF(0f, 0f, 720f, 720f)
    private val from = RectF(); private val goal = RectF(0f, 0f, 720f, 720f)
    fun place(to: RectF, now: Boolean) { if (now) { frame.set(1f); window.set(to); goal.set(to); a.shape(window); invalidate() } else if (goal != to) { from.set(window); goal.set(to); frame.set(0f); frame.go(1f, 250f) } }
    private fun move() { if (frame.at < 1f || window != goal) { val t = frame.at; window.set(from.left + (goal.left - from.left) * t, from.top + (goal.top - from.top) * t, from.right + (goal.right - from.right) * t, from.bottom + (goal.bottom - from.bottom) * t); a.shape(window) } }

    // ---- Focus box

    private var boxX = 360f; private var boxY = 360f; private var box = Box.NONE; private val boxed = Glide { invalidate() }; private val beat = Glide(1f) { invalidate() }; private var locks = false
    private enum class Box { NONE, SEEK, DONE }
    fun aim(x: Float, y: Float, lock: Boolean) {
        boxX = x.coerceIn(window.left + 80f, window.right - 80f); boxY = y.coerceIn(window.top + 80f, window.bottom - 80f)
        box = Box.SEEK; locks = lock; removeCallbacks(hide); boxed.set(1f); beat.set(1.2f); beat.go(1f, 150f)
    }
    fun sharp(ok: Boolean) {
        if (box == Box.NONE) return
        if (ok) { box = Box.DONE; beat.go(.9f, 100f) { beat.go(1f, 100f) } }
        if (!locks || !ok) postDelayed(hide, 500)
        invalidate()
    }
    private val hide = Runnable { boxed.go(0f, 600f, ease = Swipe::inOut) { box = Box.NONE } }
    fun unaim() { locks = false; removeCallbacks(hide); boxed.go(0f, 200f) { box = Box.NONE } }

    // ---- Zoom

    private val zoomed = Glide { invalidate() }; private val unzoom = Runnable { zoomed.go(0f, 200f) }
    fun zoom(to: Float) { a.lens.zoom(to); zoomed.set(1f); removeCallbacks(unzoom); postDelayed(unzoom, 1500) }

    // ---- Drawing

    override fun onDraw(c: Canvas) {
        move()
        fill.color = BEHIND
        if (window.left > 0f) { c.drawRect(0f, 0f, window.left, 720f, fill); c.drawRect(window.right, 0f, 720f, 720f, fill) }
        if (window.top > 0f) { c.drawRect(0f, 0f, 720f, window.top, fill); c.drawRect(0f, window.bottom, 720f, 720f, fill) }
        if (dawn.at > 0f) { fill.color = Look.fade(BEHIND, dawn.at); c.drawRect(window, fill) }
        a.review?.let { fill.color = BEHIND; c.drawRect(0f, 0f, 720f, 720f, fill); whole(c, it, 1f) }
        if (a.wish.on(Wish.GRID) && a.review == null) { fill.color = 0x80FFFFFF.toInt(); for (n in 1..2) { val x = window.left + window.width() * n / 3; val y = window.top + window.height() * n / 3; c.drawRect(x - 1, window.top, x + 1, window.bottom, fill); c.drawRect(window.left, y - 1, window.right, y + 1, fill) } }
        if (box != Box.NONE && a.review == null) brackets(c)
        if (zoomed.at > 0f) bar(c)
        if (flash.at > 0f) { fill.color = Color.argb((255 * flash.at).toInt(), 255, 255, 255); c.drawRect(window, fill) }
        if (veil.at > 0f) {
            still?.let { fill.color = Look.fade(Color.BLACK, veil.at); c.drawBitmap(it, null, window, fill) }
            fill.color = Color.argb((178 * veil.at).toInt(), 0, 0, 0); c.drawRect(0f, 0f, 720f, 720f, fill)
            if (sign.isNotEmpty()) { if (sign[0].isLowerCase()) Look.icon(c, sign, 360f, 340f, 160f, Color.WHITE, veil.at); words.alpha = (255 * veil.at).toInt(); c.drawText(what, 360f, if (sign[0].isLowerCase()) 466f else 372f, words) }
        }
        val k = seen.at * (1f - veil.at)
        if (k > 0f) { val n = c.saveLayerAlpha(0f, 0f, 720f, 720f, (255 * k).toInt()); for (b in Key.entries) if (has(b)) button(c, b); tops(c); c.restoreToCount(n) }
        if (a.counting) count(c)
        if (peek > 0f) peek(c)
        a.offer?.let { offer(c, it) }
    }

    private fun button(c: Canvas, k: Key) {
        val lit = pad && at == k; val down = pressed == k || a.pushed && k == Key.MAIN
        if (k == Key.SHOT || k == Key.MORE) {
            fill.color = if (lit) Look.FOCUS else PLATE; c.drawRect(k.x, k.y, k.x + 96f, k.y + 96f, fill)
            val b = a.last
            if (k == Key.SHOT && !a.card && b != null) {
                if (peek > 0f) return
                val s = 1.4f - .4f * grown.at; val m = if (lit) 6f else 0f
                c.save(); c.clipRect(0f, 480f, 240f, 720f); c.scale(s, s, 48f, 672f); fill.color = Color.BLACK; fill.alpha = (255 * grown.at).toInt()
                c.drawBitmap(b, crop(b), RectF(m, 624f + m, 96f - m, 720f - m), fill); fill.alpha = 255; c.restore()
                if (a.lastFilm) { fill.color = 0x66000000; c.drawCircle(48f, 672f, 24f, fill); Look.icon(c, "play-fill", 50f, 672f, 28f, Color.WHITE) }
            } else Look.icon(c, icon(k), k.cx, k.cy, 56f, Color.WHITE, if (down) .6f else 1f)
            return
        }
        c.save(); if (down) c.scale(1.1f, 1.1f, k.cx, k.cy)
        fill.color = Look.fade(if (down) Look.FOCUS else if (lit) Look.ACCENT else PLATE and 0xFFFFFF or 0xFF000000.toInt(), .85f)
        c.drawCircle(k.cx, k.cy, if (k == Key.MAIN) 59f else 40f, fill)
        if (k == Key.MAIN && (lit || down)) { wire.strokeWidth = 8f; wire.color = Look.fade(fill.color, .8f); c.drawCircle(k.cx, k.cy, 68f, wire) }
        if (k == Key.LEFT && a.filming && a.lens.torch && !lit && !down) { wire.strokeWidth = 3f; wire.color = Look.ACCENT; c.drawCircle(k.cx, k.cy, 38f, wire) }
        Look.icon(c, icon(k), k.cx, k.cy, if (k == Key.MAIN) 64f else 46f, Color.WHITE); c.restore()
    }
    private fun crop(b: Bitmap): Rect { val s = min(b.width, b.height); return Rect((b.width - s) / 2, (b.height - s) / 2, (b.width + s) / 2, (b.height + s) / 2) }

    private fun tops(c: Canvas) {
        for ((n, o) in marks.withIndex()) { val x = 16f + 84f * n; fill.color = 0x66000000; c.drawCircle(x + 32f, down() + 48f, 32f, fill); touch.sign(c, o.icons[a.wish[o]], x + 32f, down() + 48f, Color.WHITE, 1f) }
        if (a.filming) {
            val s = a.long; val t = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
            val w = clock.measureText(t) + 50f; val x = 360f - w / 2
            fill.color = 0xDD323232.toInt(); c.drawRoundRect(x, 8f, x + w, 48f, 20f, 20f, fill)
            fill.color = Look.fade(0xFFFF3333.toInt(), if (SystemClock.uptimeMillis() / 600 % 2 == 0L) 1f else .5f); c.drawCircle(x + 21f, 28f, 6f, fill)
            c.drawText(t, x + 34f, 39f, clock); postInvalidateDelayed(200)
        }
    }
    private fun down() = if (a.offer != null) 96f else 0f

    private val corner = Path()
    private fun brackets(c: Canvas) {
        c.save(); c.scale(beat.at, beat.at, boxX, boxY)
        corner.reset(); for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) { corner.moveTo(boxX + sx * 78f, boxY + sy * 42f); corner.lineTo(boxX + sx * 78f, boxY + sy * 78f); corner.lineTo(boxX + sx * 42f, boxY + sy * 78f) }
        wire.strokeWidth = 8f; wire.color = Look.fade(0x80000000.toInt(), boxed.at); c.drawPath(corner, wire)
        wire.strokeWidth = 4f; wire.color = Look.fade(if (box == Box.DONE) 0xFF779933.toInt() else Color.WHITE, boxed.at); c.drawPath(corner, wire)
        if (locks && box == Box.DONE) Look.icon(c, "lock-fill", boxX, boxY + 62f, 30f, 0xFF779933.toInt(), boxed.at)
        c.restore()
    }
    private fun bar(c: Canvas) {
        val z = a.lens.zooms; val part = (ln(a.lens.zoom / z.start) / ln(z.endInclusive / z.start)).coerceIn(0f, 1f)
        fill.color = Look.fade(0x85616161.toInt(), zoomed.at); c.drawRoundRect(695f, 257f, 705f, 463f, 5f, 5f, fill); fill.color = Look.fade(0x66000000, zoomed.at); c.drawRoundRect(696f, 258f, 704f, 462f, 4f, 4f, fill)
        if (part > 0f) { val h = max(12f, 204f * part); fill.color = Look.fade(Color.WHITE, zoomed.at); c.drawRoundRect(696f, 360f - h / 2, 704f, 360f + h / 2, 4f, 4f, fill) }
    }
    private fun count(c: Canvas) {
        val left = a.until - SystemClock.uptimeMillis(); if (left <= 0) return
        val t = 1000f - (left % 1000); val n = ((left + 999) / 1000).toString()
        val (w, k) = if (t < 300f) (1.6f - .6f * Swipe.outCubic(t / 300f)) to t / 300f else if (t < 500f) 1f to 1f else ((t - 500f) / 300f).coerceAtMost(1f).let { 1f - .6f * Swipe.outCubic(it) to 1f - it }
        c.save(); c.scale(w, 1f, 360f, 180f); digit.style = Paint.Style.STROKE; digit.strokeWidth = 4f; digit.color = Look.fade(Color.BLACK, k); c.drawText(n, 360f, 232f, digit)
        digit.style = Paint.Style.FILL; digit.color = Look.fade(Color.WHITE, k); c.drawText(n, 360f, 232f, digit); c.restore(); postInvalidateOnAnimation()
    }
    /** A code in the viewfinder, in the place of BlackBerry's suggestions. */
    private fun offer(c: Canvas, o: Codes.Offer) {
        fill.color = if (pressedTop) Look.FOCUS else Color.BLACK; c.drawRect(0f, 0f, 720f, 96f, fill)
        Look.icon(c, o.icon, 56f, 48f, 52f, Color.WHITE)
        c.drawText(o.title, 104f, 42f, head); val t = Look.short(o.text, line, 510f); c.drawText(t, 0, t.length, 104f, 76f, line)
        Look.icon(c, "x", 672f, 48f, 40f, Color.WHITE)
    }
    private fun whole(c: Canvas, b: Bitmap, k: Float) { val s = min(720f / b.width, 720f / b.height); val w = b.width * s / 2; val h = b.height * s / 2; fill.color = Color.BLACK; fill.alpha = (255 * k).toInt(); c.drawBitmap(b, null, RectF(360f - w, 360f - h, 360f + w, 360f + h), fill); fill.alpha = 255 }

    // ---- Peek at the last picture

    private var peek = 0f; private var tab = -1; private val fall: Glide = Glide { fell() }; private fun fell() { peek = fall.at; invalidate() }
    private val opened = Glide { invalidate() }
    private fun peek(c: Canvas) {
        val b = a.lastBig ?: a.last ?: return
        fill.color = Color.argb((255 * min(1f, peek * 1.4f)).toInt(), 0, 0, 0); c.drawRect(0f, 0f, 720f, 720f, fill)
        val s = min(720f / b.width, 720f / b.height); val w1 = b.width * s; val h1 = b.height * s
        // The square thumbnail takes the picture's shape first, and then grows.
        val sq = crop(b); val u = min(1f, peek / .13f)
        val src = Rect((sq.left * (1 - u)).toInt(), (sq.top * (1 - u)).toInt(), (sq.right + (b.width - sq.right) * u).toInt(), (sq.bottom + (b.height - sq.bottom) * u).toInt())
        val w = 96f + (w1 - 96f) * peek; val h = w / (src.width().toFloat() / src.height()); val cx = 48f + 312f * peek; val cy = 672f - 312f * peek
        fill.color = Color.BLACK; c.drawBitmap(b, src, RectF(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2), fill)
        if (peek >= 1f) for ((n, t) in listOf("share-network" to "Share", "trash" to "Delete").withIndex()) {
            val y = 264f + 96f * n; val x = 720f - if (tab == n) 80f + 288f * opened.at else 80f
            fill.color = PLATE; c.drawRect(x, y, 720f, y + 96f, fill); Look.icon(c, t.first, x + 40f, y + 48f, 52f, Color.WHITE)
            if (tab == n) { fill.color = Look.ACCENT; c.drawRect(x, y, x + 4f, y + 96f, fill); c.save(); c.clipRect(x, y, 720f, y + 96f); words.textAlign = Paint.Align.LEFT; words.alpha = 255; c.drawText(t.second, x + 92f, y + 60f, words); words.textAlign = Paint.Align.CENTER; c.restore() }
        }
    }
    private fun drop() { val n = tab; tab = -1; opened.set(0f); if (peek >= 1f && n == 0) a.share() else if (peek >= 1f && n == 1) a.discard(); fall.set(peek); fall.go(0f, 200f) }

    // ---- Touch

    private var at = Key.MAIN; private var pad = false; private var pressed: Key? = null; private var pressedTop = false
    private var x0 = 0f; private var y0 = 0f; private var t0 = 0L; private var does = Does.NONE; private var span = 0f; private var zoom0 = 1f
    private enum class Does { NONE, KEY, TAP, HELD, ZOOM, PEEK, TOP }
    private val long = Runnable {
        when (does) {
            Does.KEY -> if (pressed == Key.MAIN) a.hold() else if (pressed == Key.SHOT && !a.card) { does = Does.PEEK; a.big(); performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); fall.set(peek); fall.go(1f, 200f) }
            Does.TAP -> if (!a.filming && window.contains(x0, y0)) { does = Does.HELD; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); a.focus(x0, y0, true) }
            else -> {}
        }
    }
    private fun key(x: Float, y: Float) = Key.entries.firstOrNull { has(it) && if (it.size == 96f) x >= it.x && x < it.x + 96f && y >= it.y else hypot(x - it.cx, y - it.cy) < it.size / 2 + 10f }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.x; y0 = e.y; t0 = e.eventTime; pad = false; fall.stop(); does = Does.NONE
                if (a.counting) { a.cancel(); return true }
                if (veiled) return true
                if (a.offer != null && e.y < 96f) { does = Does.TOP; pressedTop = e.x < 624f; invalidate(); return true }
                pressed = key(e.x, e.y); does = if (pressed != null) Does.KEY else if (a.review == null) Does.TAP else Does.NONE
                postDelayed(long, if (pressed == Key.MAIN) 300L else 500L)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (e.pointerCount == 2 && (does == Does.TAP || does == Does.HELD)) { removeCallbacks(long); does = Does.ZOOM; span = reach(e); zoom0 = a.lens.zoom }
            MotionEvent.ACTION_MOVE -> when (does) {
                Does.ZOOM -> if (e.pointerCount >= 2) zoom(zoom0 * reach(e) / max(1f, span))
                Does.KEY -> {
                    val go = max(e.x - x0, y0 - e.y)
                    if (pressed == Key.SHOT && !a.card && go > slop) { does = Does.PEEK; removeCallbacks(long); a.big() }
                    else if (pressed != null && key(e.x, e.y) != pressed) { if (pressed == Key.MAIN) a.letGo(); pressed = null; does = Does.NONE; removeCallbacks(long) }
                }
                Does.TAP -> if (hypot(e.x - x0, e.y - y0) > slop * 2) { does = Does.NONE; removeCallbacks(long) }
                else -> {}
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(long); val k = pressed; pressed = null
                when (does) {
                    Does.KEY -> if (k != null) press(k)
                    Does.TAP -> {
                        val n = marks.indices.firstOrNull { e.x >= 8f + 84f * it && e.x < 92f + 84f * it && e.y >= down() + 8f && e.y < down() + 92f }
                        if (n != null) a.choose(marks[n], 0, true) else if (window.contains(e.x, e.y)) { if (locks) { unaim(); a.lens.free() } else if (hypot(e.x - 360f, e.y - 360f) < 80f && box != Box.NONE && boxX != 360f) { a.lens.free(); unaim() } else a.focus(e.x, e.y, false) }
                    }
                    Does.PEEK -> drop()
                    Does.TOP -> { pressedTop = false; if (e.y < 110f) if (x0 >= 624f) a.skip() else a.take() }
                    else -> {}
                }
                does = Does.NONE
            }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(long); if (pressed == Key.MAIN) a.letGo(); pressed = null; pressedTop = false; if (does == Does.PEEK) { tab = -1; drop() }; does = Does.NONE }
        }
        if (does == Does.PEEK && e.actionMasked == MotionEvent.ACTION_MOVE) {
            val far = hypot(max(0f, e.x - x0), max(0f, y0 - e.y))
            if (peek < 1f || !fall.moving && far < 230f && tab < 0 && e.eventTime - t0 < 500) { if (far > slop) { fall.stop(); peek = max(peek * if (fall.moving) 0f else 1f, 0f); peek = min(1f, far / 230f) } }
            val n = if (peek >= 1f && e.x > 600f) when (e.y) { in 264f..360f -> 0; in 360f..456f -> 1; else -> -1 } else -1
            if (n != tab) { tab = n; opened.set(0f); if (n >= 0) opened.go(1f, 150f) }
        }
        invalidate(); return true
    }
    private fun reach(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))

    fun press(k: Key) {
        when {
            a.review != null -> if (k == Key.LEFT) a.again() else a.accept()
            a.filming -> when (k) { Key.LEFT -> { a.lens.torch = !a.lens.torch; a.lens.run() }; Key.MAIN -> if (a.card) a.stop() else a.shoot(); else -> a.stop() }
            else -> when (k) { Key.SHOT -> if (a.card) a.leave() else a.pictures(); Key.LEFT -> a.turn(); Key.MAIN -> if (a.films) a.film() else a.shoot(); Key.RIGHT -> a.film(); Key.MORE -> a.choices.open() }
        }
        invalidate()
    }

    // ---- Keys

    /** Moves the highlight with the trackpad. Up and down zoom. */
    fun key(code: Int): Boolean {
        val all = Key.entries.filter(::has)
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { val by = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1; val n = all.indexOf(at); at = if (n < 0) Key.MAIN else all[(n + by).coerceIn(all.indices)]; pad = true }
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (a.review == null) zoom(a.lens.zoom * if (code == KeyEvent.KEYCODE_DPAD_UP) 1.15f else 1 / 1.15f)
            else -> return false
        }
        invalidate(); return true
    }
    /** The highlighted control, which the trackpad's click presses. */
    val picked get() = if (pad && has(at)) at else Key.MAIN

    private companion object { const val BEHIND = 0xFF262626.toInt(); const val PLATE = 0xE6282828.toInt() }
}
