package dev.tenshell.pics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.text.format.DateUtils
import android.util.LruCache
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.VelocityTracker
import android.view.WindowInsets
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Held
import dev.tenshell.kit.Page
import dev.tenshell.ui.Look
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

/**
 * One picture or video on the whole screen. A swipe moves to the next one, two fingers zoom.
 * The header and the bar leave after seven seconds, as in BlackBerry 10, and a tap brings them back.
 */
class ViewPage(context: Context, first: Shot, private val list: () -> List<Shot>) : Page(context) {
    private var shots = list().ifEmpty { listOf(first) }
    private var n = shots.indexOfFirst { it.key == first.key }.coerceAtLeast(0)
    private val shot get() = shots[n]
    override fun lets(x: Float, y: Float) = false

    // ---- Pictures

    private class Full(val it: Drawable, val w: Float, val h: Float)
    private val full = LruCache<String, Full>(4); private val asked = HashSet<String>(); private val bad = HashSet<String>()
    private fun key(s: Shot) = "${s.key} ${s.changed}"
    private fun full(s: Shot): Full? {
        val k = key(s); full[k]?.let { return it }
        if (s.film && !s.ours || k in bad || !asked.add(k)) return null
        Desk.work.execute {
            val d = try { if (s.film) null else ImageDecoder.decodeDrawable(ImageDecoder.createSource(context.contentResolver, s.uri)) { d, i, _ -> val most = max(i.size.width, i.size.height); if (most > MOST) { val by = MOST.toFloat() / most; d.setTargetSize(max(1, (i.size.width * by).toInt()), max(1, (i.size.height * by).toInt())) } } }
                catch (e: Exception) { null }
            post { asked -= k; if (d == null) bad += k else { d.callback = this; d.setBounds(0, 0, d.intrinsicWidth, d.intrinsicHeight); full.put(k, Full(d, d.intrinsicWidth.toFloat(), d.intrinsicHeight.toFloat())); stir() }; invalidate() }
        }
        return null
    }
    override fun verifyDrawable(d: Drawable) = d is AnimatedImageDrawable || super.verifyDrawable(d)
    /** Only the picture in view moves. */
    private fun stir() { for ((k, f) in full.snapshot()) (f.it as? AnimatedImageDrawable)?.let { if (k == key(shot)) it.start() else it.stop() } }

    private val film = Film(context) { invalidate() }
    init {
        addView(film.view, 0, LayoutParams(W.toInt(), H.toInt())); film.view.visibility = INVISIBLE
        foot.dark = true; bars()
    }
    private fun bars() = foot.set {
        start = Foot.Start.BACK; onStart = { pages.back() }
        left = Act("Share", "share-network") { Deeds.share(this@ViewPage, listOf(shot)) }
        middle = if (shot.ours) Act(if (shot.star) "Unfavorite" else "Favorite", if (shot.star) "star-fill" else "star") { Deeds.star(this@ViewPage, listOf(shot)) } else null
        right = if (shot.ours) Act("Delete", "trash") { Deeds.delete(this@ViewPage, listOf(shot)) } else null
        dots = true; onDots = { pages.menu() }
    }

    // ---- Place. [slip] moves the whole row of pictures, [zoom], [ox] and [oy] the picture in view.

    private val slip: Glide = Glide { invalidate() }
    private val zoom: Glide = Glide(1f) { if (zoom0 > 0f) { val k = zoom.at / zoom0; ox = fx - (fx - ox0) * k; oy = fy - (fy - oy0) * k; fit() }; invalidate() }
    private var zoom0 = 0f; private var ox0 = 0f; private var oy0 = 0f; private var fx = 0f; private var fy = 0f
    private var ox = 0f; private var oy = 0f
    private val drift: Glide = Glide { ox = dx0 + dx * drift.at; oy = dy0 + dy * drift.at; fit(); invalidate() }
    private var dx0 = 0f; private var dy0 = 0f; private var dx = 0f; private var dy = 0f
    private val zoomed get() = zoom.at > 1.01f

    private fun size(s: Shot): Pair<Float, Float>? = full[key(s)]?.let { it.w to it.h } ?: if (s === shot && film.on && film.w > 0) film.w.toFloat() to film.h.toFloat() else if (s.w > 0 && s.h > 0) (if (s.turn % 180 == 0) s.w.toFloat() to s.h.toFloat() else s.h.toFloat() to s.w.toFloat()) else null
    /** How far the picture in view may move from the center before its edge is inside the screen. */
    private fun room(): Pair<Float, Float> { val (w, h) = size(shot) ?: return 0f to 0f; val k = minOf(W / w, H / h) * zoom.at; return max(0f, (w * k - W) / 2) to max(0f, (h * k - H) / 2) }
    private fun fit() { val (x, y) = room(); ox = ox.coerceIn(-x, x); oy = oy.coerceIn(-y, y) }
    private fun zoomTo(to: Float, x: Float, y: Float, ms: Float = 250f) { drift.stop(); zoom0 = zoom.at; ox0 = ox; oy0 = oy; fx = x - W / 2; fy = y - H / 2; zoom.go(to.coerceIn(1f, MAX), ms) { zoom0 = 0f } }

    // ---- Drawing

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG); private val m = Matrix()
    override fun onDraw(c: Canvas) {
        fill.color = Color.BLACK; c.drawRect(0f, 0f, W, H, fill)
        val t = mix.at
        if (from != null && t < 1f) { picture(c, from!!, 0f, 1f - t, false); picture(c, shot, 0f, t, false); return }
        if (slip.at != 0f) { shots.getOrNull(n - 1)?.takeIf { slip.at > 0f }?.let { picture(c, it, slip.at - W - GAP, 1f, false) }; shots.getOrNull(n + 1)?.takeIf { slip.at < 0f }?.let { picture(c, it, slip.at + W + GAP, 1f, false) } }
        picture(c, shot, slip.at, 1f, true)
        // Read the neighbours ahead, so a swipe shows them at once.
        if (full[key(shot)] != null || shot.film) { shots.getOrNull(n + 1)?.let(::full); shots.getOrNull(n - 1)?.let(::full) }
    }
    private fun picture(c: Canvas, s: Shot, x: Float, alpha: Float, here: Boolean) {
        val f = full(s); val b: Bitmap? = if (f == null) Thumbs.of(context, s) { invalidate() } else null
        val (w, h) = if (f != null) f.w to f.h else size(s) ?: b?.let { it.width.toFloat() to it.height.toFloat() } ?: (0f to 0f)
        if (w > 0f) {
            val k = minOf(W / w, H / h) * if (here) zoom.at else 1f
            c.save(); c.translate(W / 2 + x + if (here) ox else 0f, H / 2 + if (here) oy else 0f); c.scale(k, k); c.translate(-w / 2, -h / 2)
            if (f != null) {
                val d = f.it
                if (d is BitmapDrawable) { paint.alpha = (alpha * 255).toInt(); c.drawBitmap(d.bitmap, 0f, 0f, paint) } else { d.alpha = (alpha * 255).toInt(); d.draw(c) }
            } else if (b != null) { m.setScale(w / b.width, h / b.height); paint.alpha = (alpha * 255).toInt(); c.drawBitmap(b, m, paint) }
            c.restore()
        }
        if (s.film && !(here && film.on)) {
            fill.color = Look.fade(0x99000000.toInt(), alpha); c.drawCircle(W / 2 + x, H / 2, 56f, fill); Look.icon(c, "play-fill", W / 2 + x + 4f, H / 2, 56f, Look.fade(Color.WHITE, alpha))
        } else if (key(s) in bad) { plain.color = 0xFF9A9A9A.toInt(); c.drawText("This picture can't be shown", W / 2 + x, H / 2, plain) }
    }
    private val plain = Look.words(28f, Look.regular, 0, Paint.Align.CENTER); private val head = Look.text(30f, Look.regular, Color.WHITE); private val time = Look.text(24f, Look.regular, Color.WHITE)

    override fun dispatchDraw(c: Canvas) {
        film.view.translationX = slip.at; film.view.scaleX = zoom.at; film.view.scaleY = zoom.at
        super.dispatchDraw(c)
        val a = face.at; if (a <= 0f) return
        if (shots.size > 1 || shot.star) {
            fill.color = Look.fade(0xE6262626.toInt(), a); c.drawRect(0f, 0f, W, BAR + 56f, fill)
            head.color = Look.fade(Color.WHITE, a); if (shots.size > 1) c.drawText("${n + 1} of ${shots.size}", 18f, BAR + 38f, head)
            if (shot.star) Look.icon(c, "star-fill", W - 34f, BAR + 27f, 34f, Color.WHITE, a)
        } else { fill.color = Look.fade(0xE6262626.toInt(), a); c.drawRect(0f, 0f, W, BAR, fill) }
        if (film.on) {
            c.save(); c.translate(0f, 160f * (1 - a)); fill.color = 0xE6262626.toInt(); c.drawRect(0f, LINE - 32f, W, FOOT, fill)
            val long = max(1, film.long); val at = (if (seek >= 0f) seek else film.at.toFloat() / long).coerceIn(0f, 1f); val x = LEFT + (RIGHT - LEFT) * at
            Look.icon(c, if (film.plays) "pause-fill" else "play-fill", 38f, LINE, 40f, Color.WHITE)
            time.textAlign = Paint.Align.LEFT; c.drawText(DateUtils.formatElapsedTime((at * long / 1000).toLong()), 74f, LINE + 8f, time); time.textAlign = Paint.Align.RIGHT; c.drawText(DateUtils.formatElapsedTime(long / 1000L), W - 18f, LINE + 8f, time)
            fill.color = 0xFF6A6A6A.toInt(); c.drawRect(LEFT, LINE - 3f, RIGHT, LINE + 3f, fill); fill.color = Look.ACCENT; c.drawRect(LEFT, LINE - 3f, x, LINE + 3f, fill); fill.color = Color.WHITE; c.drawCircle(x, LINE, if (seek >= 0f) 18f else 13f, fill)
            c.restore(); if (film.plays) postInvalidateDelayed(60)
        }
    }

    // ---- Header and bar

    private val face: Glide = Glide(1f) { foot.translationY = 160f * (1 - face.at); invalidate() }
    private val leave = Runnable { if (onTop && !pages.menu.up && !pages.dialog.up && foot.lit < 0 && seek < 0f) show(false) else stay() }
    private fun stay() { removeCallbacks(leave); postDelayed(leave, 7000) }
    private fun show(on: Boolean) {
        removeCallbacks(leave); if (on) stay() else foot.light(-1)
        face.go(if (on) 1f else 0f, 200f)
        windowInsetsController?.let { if (on) it.show(WindowInsets.Type.statusBars()) else { it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; it.hide(WindowInsets.Type.statusBars()) } }
    }
    private val shown get() = face.to > 0f

    override fun came() { show(!slides); stir(); if (slides) { removeCallbacks(next); postDelayed(next, 3000) } }
    override fun left() { halt(); film.pause(); removeCallbacks(leave); windowInsetsController?.show(WindowInsets.Type.statusBars()) }
    private val hear = { fresh() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Media.hear(context, hear) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Media.unhear(hear); film.stop(); removeCallbacks(next); removeCallbacks(leave) }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); if (v != VISIBLE) { halt(); film.pause() } }

    /** After a change the same picture stays in view, or the one that took its place. */
    private fun fresh() {
        if (!shot.ours) return
        val l = list(); if (l.isEmpty()) { if (pages.top === this) pages.pop() else shots = listOf(shot); return }
        val k = shot.key; val at = l.indexOfFirst { it.key == k }
        shots = l; if (at < 0) { n = n.coerceAtMost(l.size - 1); settle() } else n = at
        bars(); invalidate()
    }

    // ---- Moving from one to the next

    private fun settle() { film.stop(); zoom.set(1f); ox = 0f; oy = 0f; zoom0 = 0f; bars(); stir(); invalidate() }
    private fun turn(by: Int, ms: Float = Glide.ms(W)) {
        val to = n + by; if (to !in shots.indices) { slip.go(0f, Glide.ms(slip.at)); return }
        if (slip.moving && slip.to != 0f) done(if (slip.to < 0) 1 else -1).also { if (n + by !in shots.indices) return }
        if (film.on) film.pause()
        slip.go(-by * (W + GAP), ms) { done(by) }
    }
    private fun done(by: Int) { slip.set(0f); n = (n + by).coerceIn(shots.indices); settle() }

    // ---- Slideshow: a picture for three seconds, then a fade of one second

    private var slides = false; private var from: Shot? = null
    private val mix: Glide = Glide(1f) { invalidate() }
    private val next = object : Runnable { override fun run() {
        if (!slides) return
        val to = (1..shots.size).map { (n + it) % shots.size }.firstOrNull { !shots[it].film } ?: return halt()
        if (to != n && full(shots[to]) == null && key(shots[to]) !in bad) { postDelayed(this, 100); return }
        from = shot; n = to; zoom.set(1f); ox = 0f; oy = 0f; mix.set(0f); mix.go(1f, 1000f, ease = Glide::straight) { from = null; settle() }
        (1..shots.size).map { (n + it) % shots.size }.firstOrNull { !shots[it].film }?.let { full(shots[it]) }
        postDelayed(this, 4000)
    } }
    fun play() { if (shots.none { !it.film }) return; slides = true; keepScreenOn = true; film.stop(); show(false); if (isAttachedToWindow) { removeCallbacks(next); postDelayed(next, if (shot.film) 0 else 3000) } }
    private fun halt(): Unit { if (!slides) return; slides = false; keepScreenOn = false; removeCallbacks(next); mix.set(1f); from = null; settle() }

    // ---- Touch

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var lx = 0f; private var ly = 0f
    private var way = 0      // 1 pictures, 2 inside a zoomed picture, 3 two fingers, 4 the video's line, 5 nothing more
    private var tapped = 0L; private var tx = 0f; private var ty = 0f
    private var seek = -1f
    private val single = Runnable { tap() }
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val was = zoom.at; val to = (was * d.scaleFactor).coerceIn(.7f, MAX * 1.2f); val k = to / was; val fx = d.focusX - W / 2; val fy = d.focusY - H / 2
            zoom0 = 0f; zoom.set(to); ox = fx - (fx - ox) * k; oy = fy - (fy - oy) * k; fit(); invalidate(); return true
        }
    }).apply { isQuickScaleEnabled = false }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(e); pinch.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (slides) { halt(); show(true); way = 5; return true }
                x0 = e.x; y0 = e.y; lx = e.x; ly = e.y; way = 0; drift.stop(); foot.light(-1)
                // A finger stops a picture that is still moving and takes it along.
                if (slip.moving) { val to = slip.to; slip.stop(); if (to != 0f) { val by = if (to < 0) 1 else -1; val at = slip.at + by * (W + GAP); n = (n + by).coerceIn(shots.indices); settle(); slip.set(at) }; way = 1 }
                if (film.on && shown && e.y in LINE - 36f..FOOT) { way = 4; if (e.x > LEFT - 24f) line(e.x) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (way < 4) { removeCallbacks(single); tapped = 0; if (slip.at != 0f) slip.go(0f, 150f); way = 3 }
            MotionEvent.ACTION_MOVE -> {
                if (way == 0 && hypot(e.x - x0, e.y - y0) > 12f) { way = if (zoomed) 2 else if (abs(e.x - x0) > abs(e.y - y0)) 1 else 5; lx = e.x; ly = e.y }
                val mx = e.x - lx; val my = e.y - ly; lx = e.x; ly = e.y
                when (way) {
                    1 -> drag(mx)
                    // At the edge of a zoomed picture the swipe goes on to the next one.
                    2 -> { oy += my; val (rx, _) = room(); val want = ox + mx; if (slip.at != 0f) drag(mx) else if (abs(want) > rx && abs(e.x - x0) > abs(e.y - y0)) { ox = want.coerceIn(-rx, rx); drag(want - ox) } else ox = want; fit(); invalidate() }
                    4 -> if (seek >= 0f) line(e.x)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                speed.computeCurrentVelocity(1000); val vx = speed.xVelocity; val vy = speed.yVelocity
                if (zoom.at < 1f) zoomTo(1f, W / 2, H / 2) else if (zoom.at > MAX) zoomTo(MAX, W / 2, H / 2)
                when (way) {
                    0 -> if (e.actionMasked == MotionEvent.ACTION_UP) touched(e.x, e.y)
                    1, 2 -> if (slip.at != 0f || way == 1) let(vx) else { dx0 = ox; dy0 = oy; dx = vx * .22f; dy = vy * .22f; drift.set(0f); drift.go(1f, 450f, ease = Glide::outQuart) }
                    4 -> if (seek >= 0f) { film.seek((seek * film.long).toInt()); seek = -1f } else film.turn()
                }
                stay(); invalidate()
            }
        }
        return true
    }
    private fun drag(by: Float) { val at = slip.at + by; val end = if (at > 0) n == 0 else n == shots.size - 1; slip.set(slip.at + if (end) by * .35f else by) }
    private fun let(vx: Float) {
        val at = slip.at; val by = if (vx < -400 && at < 0) 1 else if (vx > 400 && at > 0) -1 else if (abs(vx) < 400 && at < -W * .42f) 1 else if (abs(vx) < 400 && at > W * .42f) -1 else 0
        if (by != 0 && n + by in shots.indices) turn(by, Glide.ms(W - abs(at))) else slip.go(0f, Glide.ms(at))
    }
    private fun line(x: Float) { seek = ((x - LEFT) / (RIGHT - LEFT)).coerceIn(0f, 1f); film.peek((seek * film.long).toInt()); invalidate() }
    private fun touched(x: Float, y: Float) {
        if (shot.film && hypot(x - W / 2, y - H / 2) < 80f) { if (film.on) film.turn() else start(); return }
        if (shot.film) { tap(); return }
        val now = System.currentTimeMillis()
        if (now - tapped < 280 && hypot(x - tx, y - ty) < 80f) { removeCallbacks(single); tapped = 0; zoomTo(if (zoomed) 1f else 2.5f, x, y) }
        else { tapped = now; tx = x; ty = y; postDelayed(single, 280) }
    }
    private fun tap() = show(!shown)
    private fun start() { film.play(shot); show(false) }

    // ---- Trackpad and keys

    override fun back(): Boolean {
        if (slides) { halt(); show(true); return true }
        if (film.on) { film.stop(); show(true); invalidate(); return true }
        if (zoomed) { zoomTo(1f, W / 2, H / 2); return true }
        return false
    }
    override fun acts(): List<Act> = (if (!shot.film && shots.size > 1) listOf(Act("Slideshow", "slideshow", "L") { play() }) else emptyList()) + Deeds.of(this, shot, ::paper) +
        if (shot.ours && pages.before(this) !is AlbumPage) listOf(Act("View Album", "images", "V") { pages.push(AlbumPage(context, shot.albumId, shot.album)) }) else emptyList()
    override fun litActs(): Held? = null
    private fun step(x: Int, y: Int) { drift.stop(); ox += x * 120f; oy += y * 120f; val a = ox; fit(); invalidate(); if (x != 0 && abs(a - ox) > 110f) turn(-x) }
    private var clicked = false
    override fun key(code: Int, e: KeyEvent): Boolean {
        if (slides) { if (code != KeyEvent.KEYCODE_BACK && e.repeatCount == 0) { halt(); show(true) }; return true }
        val bar = foot.lit >= 0; if (shown) stay()
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (bar) foot.step(-1) else if (film.on) { film.skip(-5000); show(true) } else if (zoomed) step(1, 0) else turn(-1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (bar) foot.step(1) else if (film.on) { film.skip(5000); show(true) } else if (zoomed) step(-1, 0) else turn(1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (zoomed && !bar) step(0, -1) else if (!bar) { show(true); foot.enter() }
            KeyEvent.KEYCODE_DPAD_UP -> if (bar) foot.light(-1) else if (zoomed) step(0, 1) else show(true)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) clicked = true
            KeyEvent.KEYCODE_SPACE -> if (shot.film) { if (film.on) film.turn() else start() } else if (e.repeatCount == 0) turn(if (e.isShiftPressed) -1 else 1)
            KeyEvent.KEYCODE_I -> if (!shot.film) zoomTo(if (zoom.to < 1.01f) 1.6f else zoom.to * 1.6f, W / 2, H / 2)
            KeyEvent.KEYCODE_O -> if (!shot.film) zoomTo(zoom.to / 1.6f, W / 2, H / 2)
            KeyEvent.KEYCODE_T -> jump(0)
            KeyEvent.KEYCODE_B -> jump(shots.size - 1)
            KeyEvent.KEYCODE_N -> turn(1)
            else -> {
                if (e.repeatCount > 0) return false
                val ch = if (code == KeyEvent.KEYCODE_DEL) "Del" else e.unicodeChar.toChar().uppercase()
                (acts().firstOrNull { it.letter == ch && it.on } ?: return false).run()
            }
        }
        return true
    }
    /** Uses what is on the screen as the wallpaper, enlarged if it does not fill the square. */
    private fun paper() {
        val b = (full(shot)?.it as? BitmapDrawable)?.bitmap ?: return
        val k0 = minOf(W / b.width, H / b.height) * zoom.at; val k = maxOf(k0, W / b.width, H / b.height); val x = ((b.width * k - W) / 2).let { (ox * k / k0).coerceIn(-it, it) }; val y = ((b.height * k - H) / 2).let { (oy * k / k0).coerceIn(-it, it) }
        Desk.work.execute {
            val soft = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b
            val out = Bitmap.createBitmap(W.toInt(), H.toInt(), Bitmap.Config.ARGB_8888)
            Canvas(out).drawBitmap(soft, Matrix().apply { setScale(k, k); postTranslate((W - b.width * k) / 2 + x, (H - b.height * k) / 2 + y) }, Paint(Paint.FILTER_BITMAP_FLAG))
            Deeds.paper(this, out)
        }
    }
    private fun jump(to: Int) { if (to == n) return; slip.set(0f); n = to; settle() }
    override fun keyUp(code: Int, e: KeyEvent): Boolean {
        if (!clicked || code != KeyEvent.KEYCODE_DPAD_CENTER && code != KeyEvent.KEYCODE_ENTER) return false
        clicked = false
        if (foot.lit >= 0) foot.click() else if (!shot.film) tap() else if (film.on) { film.turn(); show(true) } else start()
        return true
    }

    companion object {
        private const val GAP = 24f; private const val MAX = 6f; private const val MOST = 3072; private const val LINE = 590f; private const val LEFT = 168f; private const val RIGHT = 612f
        /** Starts as a slideshow. */
        fun show(c: Context, list: () -> List<Shot>): ViewPage { val l = list(); return ViewPage(c, l.first { !it.film }, list).apply { slides = true; keepScreenOn = true } }
    }
}
