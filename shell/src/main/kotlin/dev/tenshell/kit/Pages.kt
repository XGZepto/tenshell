package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import dev.tenshell.kit.Page.Companion.H
import dev.tenshell.kit.Page.Companion.W
import dev.tenshell.ui.early
import dev.tenshell.ui.loud
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * A stack of pages. A new page slides in from the right over the previous one.
 * Back or a right swipe anywhere slides it out. In the Hub the page below darkens. In apps it fades.
 */
class Pages(context: Context, first: Page, private val card: Boolean) : FrameLayout(context) {
    private val list = ArrayList<Page>()
    val top get() = list.last()
    val first get() = list.first()
    val beneath get() = list.getOrNull(list.size - 2)
    val deep get() = list.size > 1
    fun has(p: Page) = p in list
    fun before(p: Page): Page? = list.getOrNull(list.indexOf(p) - 1)
    val menu = Menu(context, this)
    val dialog = Dialog(context)
    /** The toolbar for selected text. */
    val edit = EditBar(context, this)
    val ring = Ring(context)
    val toast = Toast(context)
    /** Called on Back when only the first page is left. */
    var out: () -> Unit = {}

    private var under: Page? = null
    private val x = Glide { place() }
    private val veil = Glide(1f) { invalidate() }
    private val ink = Paint(); private val edge = Paint().apply { shader = LinearGradient(-12f, 0f, 0f, 0f, 0, 0x40000000, Shader.TileMode.CLAMP) }

    init {
        clipChildren = false; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false
        descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        addView(ring); addView(edit); addView(menu); addView(dialog); addView(toast)
        add(first)
        setOnApplyWindowInsetsListener { _, i -> heard(i); i }
    }

    // ---- Keyboard, which pushes the bottom bar up in step with its animation

    private val board = Slide { top.lift(board()); ring.invalidate() }
    private fun board(): Int = board.at.roundToInt()
    private var told = 0L
    private val check = Runnable { rootWindowInsets?.let { heard(it) } }
    /** Our keyboard reports its height and animation start time. */
    fun board(tall: Int, start: Long) { told = start; board.go(tall.toFloat(), start) }
    /** Uses Android's insets for other keyboards, or when ours closes without reporting it. */
    private fun heard(i: WindowInsets) {
        val now = SystemClock.uptimeMillis(); removeCallbacks(check)
        if (now < told + QUIET) postDelayed(check, told + QUIET - now) else board.go(i.getInsets(WindowInsets.Type.ime()).bottom.toFloat(), now)
    }
    // Stop Android from also animating the keyboard.
    override fun onAttachedToWindow() { super.onAttachedToWindow(); windowInsetsController?.setAnimationsDisabled(true) }

    private fun add(p: Page) { p.pages = this; list += p; addView(p, indexOfChild(ring)) }

    /** [now]: show the page without animation. */
    fun push(p: Page, now: Boolean = false) {
        settle()
        val before = top
        add(p); under = before
        x.set(W); p.translationX = W
        before.left(); keys()
        p.lift(board())
        p.came()
        if (now) { x.set(0f); rest(); return }
        // Start the animation after the first draw so no frame is dropped.
        p.post { if (list.lastOrNull() === p) x.go(0f, if (card) Glide.ms(W) else 310f) { rest() } }
    }

    fun pop(ms: Float = if (card) Glide.ms(W - x.at) else 260f) {
        if (!deep) { out(); return }
        if (under == null) { under = list[list.size - 2]; under!!.visibility = VISIBLE }
        if (x.moving && x.to == W) { settle(); if (!deep) return; under = list[list.size - 2]; under!!.visibility = VISIBLE }
        hideKeys()
        x.go(W, ms) { drop() }
    }

    /** Replaces the top page with [p]. */
    fun swap(p: Page) { val old = top; push(p); postDelayed({ if (list.remove(old)) { old.left(); removeView(old); under = null } }, 750) }

    /** Goes back several pages to [p], with animation. */
    fun popTo(p: Page) { settle(); while (list.size > 2 && list[list.size - 2] !== p) removeView(list.removeAt(list.size - 2)); if (top !== p) pop() }

    /** Goes back to [p] without animation. */
    fun drop(p: Page) { settle(); while (list.size > 1 && top !== p) { val t = list.removeAt(list.size - 1); t.left(); removeView(t) }; under = null; x.set(0f); veil.set(1f); top.visibility = VISIBLE; top.translationX = 0f }

    private fun drop() {
        val p = list.removeAt(list.size - 1); p.left(); removeView(p)
        under = null; x.set(0f); veil.set(1f); top.visibility = VISIBLE; top.translationX = 0f
        keys(); top.came()
    }

    private fun rest() { under?.visibility = INVISIBLE; under = null; veil.set(1f) }
    private fun settle() { if (!x.moving) return; val gone = x.to == W; x.stop(); if (gone) drop() else { x.set(0f); rest() } }
    private fun place() { if (deep) top.translationX = x.at; invalidate() }

    /** Shows our selection toolbar instead of Android's floating one. */
    override fun startActionModeForChild(from: View, back: android.view.ActionMode.Callback, type: Int): android.view.ActionMode? = if (type == android.view.ActionMode.TYPE_FLOATING) edit.Mode(from, back).begin() else super.startActionModeForChild(from, back, type)

    private fun keys() { edit.mode?.finish(); edit.close(); ring.go(); hideKeys(); requestFocus() }
    fun hideKeys() {
        val field = findFocus(); if (field !is Field) return
        val start = SystemClock.uptimeMillis() + Slide.AHEAD
        if (board.to > 0f) { context.getSystemService(InputMethodManager::class.java).sendAppPrivateCommand(field, Slide.BOARD, Bundle().apply { putLong("start", start) }); board(0, start) }
        requestFocus()
    }

    override fun drawChild(c: Canvas, child: View, time: Long): Boolean {
        val more = super.drawChild(c, child, time)
        if (child === under && x.at < W) {
            val away = 1 - x.at / W
            if (card) ink.color = Color.argb((.34f * away * 255).toInt(), 0, 0, 0)
            else { val lost = max(.7f * away, 1 - veil.at); ink.color = top.colors.surface; ink.alpha = (lost * 255).toInt() }
            c.drawRect(0f, 0f, x.at, H, ink)
            c.save(); c.translate(x.at, 0f); c.drawRect(-12f, 0f, 0f, H, edge); c.restore()
        }
        return more
    }

    // ---- Swipe back

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var from = 0f
    private var took = false; private var not = false

    /** Where a page was going when a finger stopped it, or -1. */
    private var bound = -1f; private var x1 = 0f
    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (!deep || menu.up || dialog.up) return false
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = e.rawX; y0 = e.rawY; took = false; not = false
                if (x.moving) { bound = x.to; x.stop(); from = x.at; x1 = e.rawX; x0 += SLOP; took = true; return true }
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - x0; val dy = e.rawY - y0
                if (took) return true
                if (!not && abs(dy) > 14 && abs(dy) > abs(dx)) not = true
                if (!not && dx > 20 && dx > abs(dy) && top.lets(x0, y0)) {
                    took = true; from = 0f
                    under = list[list.size - 2].apply { visibility = VISIBLE }
                    hideKeys(); veil.go(.75f, 300f)
                    return true
                }
                if (dx < -20) not = true
            }
        }
        return false
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!took) return false
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> x.set((from + e.rawX - x0 - SLOP).coerceIn(0f, W))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                took = false
                speed.computeCurrentVelocity(1)
                val v = speed.xVelocity; val b = bound; bound = -1f
                // A tap on a page that is still moving lets it go on.
                if (b >= 0f && abs(e.rawX - x1) < SLOP) { if (b > 0f) x.go(W, Glide.ms(W - x.at)) { drop() } else x.go(0f, Glide.ms(x.at)) { rest() } }
                else if (e.actionMasked == MotionEvent.ACTION_UP && (v >= .4f || (v > -.4f && x.at > .42f * W))) { x.go(W, Glide.ms(W - x.at)) { drop() } }
                else x.go(0f, Glide.ms(x.at)) { rest() }
            }
        }
        return true
    }

    private fun track(e: MotionEvent) {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        val raw = MotionEvent.obtain(e).apply { offsetLocation(e.rawX - e.x, e.rawY - e.y) }; speed.addMovement(raw); raw.recycle()
    }

    // ---- Keys

    // An open dialog or menu gets the keys before the text field below it.
    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::key)
    override fun dispatchKeyEventPreIme(e: KeyEvent): Boolean {
        val c = e.keyCode
        ring.go(); if (edit.key(c, e)) return true
        if ((dialog.up || menu.up) && c != KeyEvent.KEYCODE_BACK && !loud(c)) { key(c, e); return true }
        return super.dispatchKeyEventPreIme(e)
    }

    fun key(code: Int, e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        if (dialog.up) return if (down) dialog.key(code, e) else true
        if (menu.up) return if (down) menu.key(code, e) else true
        if (code == KeyEvent.KEYCODE_DPAD_CENTER && e.repeatCount == 0) { removeCallbacks(still); if (down) { still.of(e, top); postDelayed(still, 400L) } }
        if (!down) return top.keyUp(code, e)
        if (code == KeyEvent.KEYCODE_MENU) { if (e.repeatCount == 0) menu(); return true }
        return top.key(code, e)
    }

    /** Android does not repeat a held trackpad click, so one repeat event is sent here. */
    private val still = object : Runnable {
        private var e: KeyEvent? = null; private var on: Page? = null
        fun of(e: KeyEvent, on: Page) { this.e = KeyEvent(e); this.on = on }
        override fun run() { val k = e ?: return; e = null; if (on === top && !dialog.up && !menu.up && hasWindowFocus()) top.key(k.keyCode, KeyEvent.changeTimeRepeat(k, SystemClock.uptimeMillis(), 1)) }
    }

    /** Opens the menu, from the BlackBerry key or the three dots. */
    fun menu() {
        top.chosen()?.let { menu.open(it, emptyList()); return }
        val lit = top.litActs()
        val acts = top.acts()
        if (acts.isEmpty() && lit == null) return
        if (acts.isEmpty()) menu.open(lit!!, emptyList()) else menu.open(acts, more = lit?.takeIf { it.acts.isNotEmpty() })
    }

    fun back() {
        when {
            dialog.up -> dialog.dismiss()
            menu.up -> menu.close()
            edit.up -> { edit.mode?.finish(); edit.close() }
            x.moving && x.to == W -> { settle(); if (deep) pop() else out() }
            top.back() -> {}
            deep -> pop()
            else -> out()
        }
    }

    /** Applies a theme change. */
    fun restyle() { list.forEach { it.restyle() } }

    private companion object { const val SLOP = 33f; const val QUIET = 400L }
}
