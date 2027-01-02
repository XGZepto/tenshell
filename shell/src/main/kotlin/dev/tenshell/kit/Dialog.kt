package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look
import kotlin.math.max

/** Something to choose with inside a dialog, in place of its text. */
interface Inside {
    val tall: Float
    fun draw(c: Canvas, x: Float, y: Float)
    /** A touch, with (x, y) from its own corner. */
    fun touch(e: MotionEvent, x: Float, y: Float)
    /** Return false to move on to the buttons. */
    fun key(code: Int): Boolean
    fun step(now: Long): Boolean
}

/** BlackBerry 10 question dialog, white in both themes. */
class Dialog(context: Context) : View(context) {
    private var title = ""; private var text: StaticLayout? = null
    private var acts = listOf<Act>(); private var lit = -1; private var pressed = -1
    var up = false; private set
    private val shown = Glide { invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; setShadowLayer(22f, 0f, 6f, 0x47000000) }
    private val head = Look.text(38f, Look.regular, 0xFF323232.toInt())
    private val body = Look.text(32f, Look.regular, 0xFF646464.toInt())
    private val button = Look.text(32f, Look.semibold, 0, Paint.Align.CENTER)

    /** The last button is focused at first. With three buttons, the second one is. */
    fun ask(title: String, words: String, vararg acts: Act) {
        this.title = title; this.acts = acts.toList(); lit = if (acts.size == 3) 1 else acts.size - 1; pressed = -1
        inside = null; text = if (words.isEmpty()) null else StaticLayout.Builder.obtain(words, 0, words.length, body, 570).setLineSpacing(0f, 1.05f).build()
        up = true; shown.set(0f); shown.go(1f, 200f, 50); invalidate()
    }
    private var inside: Inside? = null; private var holds = false
    fun ask(title: String, of: Inside, vararg acts: Act) { ask(title, "", *acts); inside = of; lit = -1 }
    fun dismiss() { if (!up) return; up = false; shown.go(0f, 170f, ease = Swipe::outQuad) }

    private val tall get() = inside?.let { 88f + it.tall } ?: (text?.let { 95f + it.height + 34f } ?: 110f)
    /** With three buttons, two are side by side and the third is below, as in BlackBerry 10. */
    private val rows get() = if (acts.size <= 2) 1 else acts.size - 1
    private val top get() = max(BAR_GAP, (720f - tall - rows * 82f) / 2 - 17f)

    private fun cell(n: Int): FloatArray {
        val y = top + tall
        return if (acts.size == 2 || acts.size == 3 && n < 2) floatArrayOf(50f + n * 311f, y + 2, 50f + n * 311f + 309f, y + 82) else (if (acts.size == 3) 1 else n).let { floatArrayOf(50f, y + it * 82f + 2, 670f, y + it * 82f + 82) }
    }

    override fun onDraw(c: Canvas) {
        val s = shown.at
        if (s <= 0f) return
        c.drawColor(Color.argb((204 * s * s).toInt(), 0, 0, 0))
        val y = top; val end = y + tall + rows * 82f
        val layer = c.saveLayerAlpha(0f, 0f, 720f, 720f, (255 * s).toInt())
        if (up) c.scale(.7f + .3f * s, .7f + .3f * s, 360f, (y + end) / 2)
        c.drawRect(50f, y, 670f, end, shadow)
        c.drawText(title, 75f, y + 62f, head)
        inside?.let { c.save(); c.clipRect(50f, y + 88f, 670f, y + 88f + it.tall); it.draw(c, 50f, y + 88f); c.restore(); if (it.step(System.nanoTime())) postInvalidateOnAnimation() }
        text?.let { c.save(); c.translate(75f, y + 95f); it.draw(c); c.restore() }
        fill.color = 0xFFE5E5E5.toInt(); c.drawRect(50f, y + tall, 670f, end, fill)
        for ((n, a) in acts.withIndex()) {
            val r = cell(n)
            fill.color = if (n == lit) Look.FOCUS else 0xFFF0F0F0.toInt(); c.drawRect(r[0], r[1], r[2], r[3], fill)
            if (n == pressed) { fill.color = 0x1A000000; c.drawRect(r[0], r[1], r[2], r[3], fill) }
            button.color = if (n == lit) Color.WHITE else 0xFF323232.toInt(); c.drawText(a.name, (r[0] + r[2]) / 2, (r[1] + r[3]) / 2 + 11f, button)
        }
        c.restoreToCount(layer)
    }

    private fun at(e: MotionEvent) = acts.indices.firstOrNull { val r = cell(it); e.x >= r[0] && e.x < r[2] && e.y >= r[1] && e.y < r[3] } ?: -1
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!up) return false
        inside?.let { w ->
            val y = e.y - top - 88f; if (e.actionMasked == MotionEvent.ACTION_DOWN) holds = e.x in 50f..670f && y >= 0 && y < w.tall
            if (holds) { lit = -1; w.touch(e, e.x - 50f, y); invalidate(); return true }
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = at(e); if (pressed < 0 && (e.x < 50 || e.x > 670 || e.y < top || e.y > top + tall + rows * 82f)) dismiss() }
            MotionEvent.ACTION_MOVE -> if (at(e) != pressed) pressed = -1
            MotionEvent.ACTION_UP -> { val n = pressed; pressed = -1; if (n >= 0) { lit = n; run(n) } }
            MotionEvent.ACTION_CANCEL -> pressed = -1
        }
        invalidate(); return true
    }
    private fun run(n: Int) { val a = acts.getOrNull(n) ?: return; dismiss(); a.run() }

    fun key(code: Int, e: KeyEvent): Boolean {
        val w = inside
        if (w != null && code != KeyEvent.KEYCODE_BACK) {
            if (lit < 0) { if (!w.key(code)) lit = if (acts.size == 3) 1 else acts.size - 1; invalidate(); return true }
            if (code == KeyEvent.KEYCODE_DPAD_UP && lit < 2) { lit = -1; w.key(0); invalidate(); return true }
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> lit = max(0, lit - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> lit = minOf(acts.size - 1, lit + 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) run(lit)
            KeyEvent.KEYCODE_BACK -> return false
        }
        invalidate(); return true
    }
    private companion object { const val BAR_GAP = 64f }
}

/** A short message that disappears on its own. */
class Toast(context: Context) : View(context) {
    private val p: TextPaint = Look.text(32f, Look.regular, Color.WHITE)
    private val name = Look.text(32f, Look.semibold, Look.ACCENT, Paint.Align.CENTER)
    private var text: StaticLayout? = null
    private var act: Act? = null; private var wide = 0f; private var done: () -> Unit = {}
    private val shown = Glide { invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(22f, 0f, 6f, 0x99000000.toInt()) }
    private val out = Runnable { leave() }
    private fun leave() { if (shown.to != 0f) { shown.go(0f, 160f, ease = Swipe::outQuad); val d = done; done = {}; d() } }

    fun say(words: String) {
        leave(); act = null
        val t = StaticLayout.Builder.obtain(words, 0, words.length, p, 560).setAlignment(Layout.Alignment.ALIGN_CENTER).setMaxLines(3).build()
        text = t; shown.go(1f, 250f, ease = Swipe::outQuad); removeCallbacks(out); postDelayed(out, if (t.lineCount > 2) 3700 else 2800)
    }
    /** A message with an undo button. [last] runs when it closes without the button being pressed. */
    fun offer(words: String, a: Act, last: () -> Unit) {
        leave(); act = a; done = last; wide = name.measureText(a.name) + 48f
        text = StaticLayout.Builder.obtain(words, 0, words.length, p, 500).build()
        shown.go(1f, 250f, ease = Swipe::outQuad); removeCallbacks(out); postDelayed(out, 4000)
    }
    /** Closes the message now, for example when its page closes. */
    fun end() { removeCallbacks(out); leave() }

    override fun onDraw(c: Canvas) {
        val t = text ?: return; if (shown.at <= 0f) return
        val layer = c.saveLayerAlpha(0f, 0f, 720f, 720f, (255 * shown.at).toInt()); val a = act
        if (a != null) {
            val w = p.measureText(t.text.toString()) + 48f + wide; val x = 360f - w / 2
            fill.color = 0xE6101010.toInt(); c.drawRoundRect(x, PILL, x + w, PILL + 76f, 6f, 6f, fill)
            fill.color = 0xFF4A4A4A.toInt(); c.drawRect(x + w - wide, PILL + 14f, x + w - wide + 1f, PILL + 62f, fill)
            c.drawText(a.name, x + w - wide / 2, PILL + 49f, name); c.translate(x + 24f, PILL + (76f - t.height) / 2); t.draw(c)
        } else {
            val h = t.height + 88f; val y = (720f - h) / 2
            fill.color = 0xFF282828.toInt(); c.drawRect(50f, y, 670f, y + h, fill)
            c.translate(80f, y + 44f); t.draw(c)
        }
        c.restoreToCount(layer)
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val a = act ?: return false
        if (shown.to == 0f) return false
        val w = p.measureText(text!!.text.toString()) + 48f + wide; val x = 360f - w / 2
        if (e.x < x || e.x > x + w || e.y < PILL || e.y > PILL + 76f) return false
        if (e.actionMasked == MotionEvent.ACTION_UP && e.x > x + w - wide) { done = {}; a.run(); removeCallbacks(out); leave() }
        return true
    }
    private companion object { const val PILL = 520f }
}
