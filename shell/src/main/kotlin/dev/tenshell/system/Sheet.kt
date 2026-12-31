package dev.tenshell.system

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.TextUtils
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.LinearInterpolator
import dev.tenshell.kit.Glide
import dev.tenshell.ui.Look
import dev.tenshell.ui.early
import dev.tenshell.ui.loud
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Quick Settings. It slides down with the finger, bottom row first, over the app or home. */
class Sheet(context: Context, private val status: Status) : View(context), Drawn {
    private val window: Overlay
    /** The position of the sheet's bottom edge, 0 to [FOOT]. */
    private var foot = 0f
        set(v) { field = v; if (visibility != VISIBLE && v > 0f) visibility = VISIBLE; invalidate() }
    var open = false; private set
    private var page = 0f
    private var slide: ValueAnimator? = null
    private var turn: ValueAnimator? = null
    private var lit = -1          // Focused cell, tile * 2, plus 1 for the name area.
    private var down = -1

    /** True when the brightness slider is open. Rows below move down and the slider appears in the gap. */
    private var dims = false
    private val rowsDown = Glide { invalidate() }
    private val shade = Glide { invalidate() }
    private var gripped = false; private var grip = 0f; private var held = -1f
    private var keyed = false
    private val undim = Runnable { bright() }

    private val tiles: List<Tile> get() = Tiles.make(context, status, ::bright, { dims }) { hide(0f) }
    private val pages get() = (tiles.size + PER - 1) / PER

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val date = Look.text(30f, Look.regular, Color.WHITE)
    private val net = Look.text(30f, Look.regular, Color.WHITE, Paint.Align.RIGHT)
    private val name = Look.text(26f, Look.semibold, Color.WHITE)
    private val second = Look.text(25f, Look.regular, 0xFF969696.toInt())

    init {
        visibility = GONE
        isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false
        window = Overlay(context, this, "TenShellSheet", android.view.WindowManager.LayoutParams.MATCH_PARENT, touch = true)
    }

    fun close() { slide?.cancel(); window.close() }

    // ---- Touch

    private var caught = 0f
    /** Follows a finger pulling down from the top, at [y]. Nothing shows for the first 100 px. */
    override fun pull(y: Float) { slide?.cancel(); if (foot == 0f) fresh(); foot = (y - 100f).coerceIn(0f, FOOT) }
    private fun fresh() { page = 0f; lit = -1; dims = false; keyed = false; gripped = false; removeCallbacks(undim); rowsDown.set(0f); shade.set(0f) }
    /** Opens the sheet unless the finger was moving back up. [v] is in px/ms. */
    override fun letGo(v: Float) { if (foot > 0f && v > -0.3f) show(v) else hide(v) }
    fun toggle() { if (open) hide(0f) else { fresh(); show(0f) } }

    private fun show(v: Float) {
        open = true; window.keys = true; status.read()
        // 0 is a slow pull and 1 is a flick.
        val quick = ((abs(v) - 0.5f) / 1.5f).coerceIn(0f, 1f)
        val from = foot; val past = FOOT + (0.02f + 0.02f * quick) * (FOOT - from)
        if (from >= FOOT) return
        run(from, past, 400L - (170 * quick).toLong(), { sin(PI / 2 * it).toFloat() }) { run(past, FOOT, 150, LinearInterpolator()) {} }
    }

    fun hide(v: Float) {
        open = false; window.keys = false; down = -1
        if (foot <= 0f) { visibility = GONE; return }
        val moving = v < -0.15f
        run(foot, 0f, if (moving) 250 else (205 + 75 * (foot / FOOT)).toLong(), if (moving) LinearInterpolator() else TimeInterpolator { (1 - cos(PI / 2 * it)).toFloat() }) { visibility = GONE }
    }

    private fun run(from: Float, to: Float, ms: Long, curve: TimeInterpolator, then: () -> Unit) {
        slide?.cancel()
        slide = ValueAnimator.ofFloat(from, to).apply {
            duration = ms; interpolator = curve
            addUpdateListener { foot = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                var cut = false
                override fun onAnimationCancel(a: Animator) { cut = true }
                override fun onAnimationEnd(a: Animator) { if (!cut) then() }
            })
            start()
        }
    }

    private var x0 = 0f; private var y0 = 0f; private var way = 0; private var page0 = 0f
    private var speed: VelocityTracker? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x; val y = e.y
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { speed?.recycle(); speed = VelocityTracker.obtain() }
        speed?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = x; y0 = y; way = 0; lit = -1; page0 = page; turn?.cancel()
                if (open) slide?.let { if (it.isRunning) it.cancel() }
                caught = foot
                keyed = false
                if (dims && abs(y - sliderY()) < 50f && abs(x - knob()) < 50f) { way = 3; gripped = true; grip = x - knob(); removeCallbacks(undim) }
                else { down = cell(x, y); if (down >= 0) postDelayed(hold, 500) }
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (way == 0 && abs(x - x0) > SLOP && abs(x - x0) > abs(y - y0) && y0 < foot) { way = 1; down = -1; removeCallbacks(hold) }
                else if (way == 0 && abs(y - y0) > SLOP) { way = 2; down = -1; removeCallbacks(hold) }
                when (way) {
                    1 -> { page = (page0 - (x - x0) / 720f).let { p -> if (p < 0f) p / 6 else if (p > pages - 1) pages - 1 + (p - pages + 1) / 6 else p }; invalidate() }
                    2 -> foot = (caught + minOf(0f, y - y0)).coerceAtLeast(0f)
                    3 -> dim(((x - grip - KNOB0) / KNOBWAY).coerceIn(0f, 1f))
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                speed?.computeCurrentVelocity(1)
                val vx = speed?.xVelocity ?: 0f; val vy = speed?.yVelocity ?: 0f
                val tapped = e.actionMasked == MotionEvent.ACTION_UP
                removeCallbacks(hold); if (gripped) { gripped = false; postDelayed(undim, STAYS) }
                when (way) {
                    1 -> {
                        val moved = (x0 - x) / 720f
                        val to = when { abs(vx) > 0.5f -> page0 - Math.signum(vx); abs(moved) > 1 / 6f -> page0 + Math.signum(moved); else -> page0 }
                        turnTo(to.roundToInt().coerceIn(0, pages - 1))
                    }
                    2 -> if (y < y0 && vy < 0.3f) hide(vy) else show(0f)
                    0 -> if (tapped) { if (y > FOOT || y > 530f) hide(0f) else if (down >= 0) act(down) }
                }
                down = -1; invalidate()
            }
        }
        return true
    }

    /** Turns to page [p] at a constant 1.8 px/ms. */
    private fun turnTo(p: Int) {
        turn?.cancel()
        turn = ValueAnimator.ofFloat(page, p.toFloat()).apply {
            duration = (abs(p - page) * 720f / 1.8f).toLong(); interpolator = LinearInterpolator()
            addUpdateListener { page = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun cell(x: Float, y: Float): Int {
        var under = y - 100f
        val d = dimRow()
        if (d == 3) { under += 110f * rowsDown.at; if (under > 440f) return -1 } else if (d >= 0 && under > (d + 1) * 110f) { under -= 110f * rowsDown.at; if (under < (d + 1) * 110f) return -1 }
        val row = (under / 110f).toInt()
        if (under < 0f || row > 3 || under % 110f > 90f) return -1
        val col = if (x < 358f) 0 else 1; val left = LEFT[col]
        if (x < left || x > left + 318f) return -1
        val n = page.roundToInt() * PER + row * 2 + col
        return if (n in tiles.indices) n * 2 + if (x > left + 94f) 1 else 0 else -1
    }

    private fun act(cell: Int) { val t = tiles.getOrNull(cell / 2) ?: return; if (cell % 2 == 1) t.page() else t.press(); invalidate() }

    private val hold = Runnable { val t = tiles.getOrNull(down / 2)?.takeIf { down >= 0 } ?: return@Runnable; down = -1; way = 4; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); t.page(); invalidate() }

    // ---- Brightness

    /** The row of the brightness button, or -1 if the slider is closed or on another page. */
    private fun dimRow(): Int { if (rowsDown.at == 0f && !dims) return -1; val n = tiles.indexOfFirst { it.id == "brightness" }; return if (n < 0 || n / PER != page.roundToInt()) -1 else n % PER / 2 }
    private fun sliderY(row: Int = dimRow()) = 100f + minOf(row + 1, 3) * 110f + 44f
    /** Row offset for the slider. Rows below move down, or all rows move up if the button is in the last row. */
    private fun room(row: Int, dimmer: Int) = 110f * rowsDown.at * if (dimmer == 3) -1 else if (row > dimmer) 1 else 0
    private fun knob() = KNOB0 + KNOBWAY * if (held >= 0f) held else status.brightness

    private fun bright() {
        removeCallbacks(undim)
        if (!dims) {
            dims = true; held = -1f; postDelayed(undim, STAYS)
            rowsDown.go(1f, 293f * (1 - rowsDown.at), ease = Glide::straight) { shade.go(1f, 410f, ease = { 1.3f * it - .3f * it * it }) }
        } else {
            dims = false; keyed = false
            shade.go(0f, 380f * shade.at, ease = { it * it }) { rowsDown.go(0f, 293f, ease = Glide::straight) }
        }
        invalidate()
    }
    private fun dim(to: Float) { held = to; status.brightness = to; invalidate() }

    // ---- Keys

    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (loud(code)) return false
        val last = tiles.size * 2 - 1
        if (keyed) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> dim(((if (held >= 0f) held else status.brightness) + if (code == KeyEvent.KEYCODE_DPAD_RIGHT) .05f else -.05f).coerceIn(0f, 1f))
                KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK -> { if (e.repeatCount == 0) bright(); return true }
                else -> { keyed = false; invalidate() }
            }
            removeCallbacks(undim); if (dims) postDelayed(undim, STAYS)
            return true
        }
        when (code) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_ESCAPE -> { if (e.repeatCount == 0) hide(0f) }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val first = page.roundToInt() * PER * 2
                lit = when {
                    lit < 0 -> first
                    code == KeyEvent.KEYCODE_DPAD_UP -> if (lit - 4 >= first) lit - 4 else if (first > 0) { turnTo(page.roundToInt() - 1); (lit - 4).let { if (tiles[it / 2].single) it / 2 * 2 else it } } else lit
                    code == KeyEvent.KEYCODE_DPAD_DOWN -> if (lit + 4 <= minOf(last, first + PER * 2 - 1)) lit + 4 else if (page.roundToInt() + 1 < pages && lit + 4 >= first + PER * 2) { turnTo(page.roundToInt() + 1); minOf(last, lit + 4).let { if (tiles[it / 2].single) it / 2 * 2 else it } } else lit
                    else -> {
                        val step = if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                        // A single-button tile counts as one step.
                        val one = tiles[lit / 2].single
                        var to = if (one) lit / 2 * 2 + if (step > 0) 2 else -1 else lit + step
                        val edge = if (step > 0) lit % 4 >= (if (one) 2 else 3) else lit % 4 == 0
                        if (edge) {
                            val p = page.roundToInt() + step
                            if (p !in 0 until pages) lit else { turnTo(p); (p * PER * 2).coerceAtMost(last) }
                        } else { to = to.coerceIn(0, last); if (tiles[to / 2].single) to / 2 * 2 else to }
                    }
                }
                invalidate()
            }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> if (e.repeatCount == 0 && lit >= 0) { val was = dims; act(lit); if (dims && !was) keyed = true }
            else -> return super.onKeyDown(code, e)
        }
        return true
    }

    // ---- Drawing

    override fun onDraw(c: Canvas) {
        val k = (foot / FOOT).coerceIn(0f, 1f)
        fill.color = Color.BLACK; fill.alpha = (102 * k).roundToInt(); c.drawRect(0f, 0f, 720f, 720f, fill)
        if (foot <= 0f) return
        fill.color = Color.BLACK; c.drawRect(0f, 0f, 720f, maxOf(foot, 81f), fill)
        c.save(); c.clipRect(0f, 81f, 720f, maxOf(foot, 81f)); c.translate(0f, foot - FOOT)
        val all = tiles
        if (pages > 1) for (n in 0 until pages) {
            val now = n == page.roundToInt(); fill.color = if (now) Color.WHITE else 0xFF646464.toInt()
            c.drawCircle(360f - (pages - 1) * 9f + n * 18f, 89f, if (now) 2.5f else 3.5f, fill)
        }
        val dimmer = if (rowsDown.at > 0f) all.indexOfFirst { it.id == "brightness" } else -1
        c.save(); c.clipRect(0f, 84f, 720f, 535f)
        for ((n, t) in all.withIndex()) {
            val x = LEFT[n % 2] + (n / PER - page) * 720f; val y = 100f + n % PER / 2 * 110f + if (dimmer >= 0 && n / PER == dimmer / PER) room(n % PER / 2, dimmer % PER / 2) else 0f
            if (x > 720f || x < -320f) continue
            tile(c, t, x, y, if (down / 2 == n && down >= 0) down else if (lit / 2 == n && lit >= 0 && !keyed) lit else -1)
        }
        if (dimmer >= 0 && shade.at > 0f) slider(c, (dimmer / PER - page) * 720f, sliderY(dimmer % PER / 2))
        c.restore()
        fill.color = 0xFF2E2E2E.toInt()
        for (y in intArrayOf(551, 561, 571)) c.drawRect(334f, y - 1f, 383f, y + 1f, fill)
        c.restore()
        val now = Date()
        c.drawText(SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(now), 6f, 71f, date)
        val network = when { status.airplane -> "Airplane Mode"; !status.sim -> "No SIM card"; status.service -> status.carrier; else -> "No service" }
        c.drawText(network, 712f, 71f, net)
        fill.color = 0xFF404040.toInt(); c.drawRect(0f, 79f, 720f, 81f, fill)
        Bar.draw(c, context, status)
    }

    private fun tile(c: Canvas, t: Tile, x: Float, y: Float, press: Int) {
        val on = t.on()
        fun back(l: Float, r: Float, part: Int) {
            fill.color = if (press >= 0 && (t.single || press % 2 == part)) Look.FOCUS else if (part == 0 && on && !t.single) 0xFF2F2F2F.toInt() else 0xFF1D1D1D.toInt()
            c.drawRect(l, y, r, y + 90f, fill)
        }
        if (t.single) back(x, x + 318f, 0) else { back(x, x + 90f, 0); back(x + 99f, x + 318f, 1) }
        if (on) { fill.color = 0xFF00A7DE.toInt(); c.drawRect(x, y + 85f, x + 90f, y + 90f, fill) }
        Look.tile(c, t.icon, x + 45f, y + 45f, if (on && !(press >= 0 && (t.single || press % 2 == 0))) Look.ACCENT else Color.WHITE)
        val under = t.second(); val left = x + 114f
        c.drawText(TextUtils.ellipsize(t.name, name, 196f, TextUtils.TruncateAt.END).toString(), left, y + if (under == null) 54f else 40f, name)
        if (under != null) c.drawText(TextUtils.ellipsize(under, second, 196f, TextUtils.TruncateAt.END).toString(), left, y + 77f, second)
    }

    private fun slider(c: Canvas, x0: Float, y: Float) {
        val a = shade.at; val x = x0 + knob(); val on = gripped || keyed
        fill.color = Look.fade(0xFF282828.toInt(), a); c.drawRect(x0 + 47f, y - 2f, x0 + 673f, y + 2f, fill)
        fill.color = Look.fade(0xFF087099.toInt(), a); c.drawRect(x0 + 47f, y - 2f, x, y + 2f, fill)
        if (on) { fill.color = Look.fade(0x33FFFFFF, a); c.drawCircle(x, y, 40.5f, fill) }
        fill.color = Look.fade(if (on) Color.WHITE else 0xFF727272.toInt(), a); c.drawCircle(x, y, 22.5f, fill)
    }

    private companion object { const val FOOT = 585f; const val PER = 8; const val SLOP = 12f; const val STAYS = 5000L; const val KNOB0 = 46.5f; const val KNOBWAY = 624f; val LEFT = floatArrayOf(26f, 373f) }
}
