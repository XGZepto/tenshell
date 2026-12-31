package dev.tenshell.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.FrameLayout
import dev.tenshell.kit.Field
import dev.tenshell.kit.Glide
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look

/** BlackBerry 10's folder name dialog, white in both themes. */
class NameCard(context: Context) : FrameLayout(context) {
    var up = false; private set
    private var title = ""; private var yes = ""; private var done: (String?) -> Unit = {}
    private var lit = -1; private var pressed = -1        // 0 is Cancel, 1 is the confirm button, 2 is the clear cross.
    private val shown: Glide = Glide { show() }
    private fun show() { field.alpha = shown.at; invalidate() }
    private val field: Field = Field(context, "", 28f) { invalidate() }.apply {
        isSingleLine = true; enter = { finish(true); true }
        way = { code -> if (code == KeyEvent.KEYCODE_DPAD_DOWN) { on(1); true } else false }
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; setShadowLayer(22f, 0f, 6f, 0x47000000) }
    private val head = Look.text(38f, Look.regular, 0xFF323232.toInt()); private val body = Look.text(32f, Look.regular, 0xFF646464.toInt())
    private val button = Look.text(32f, Look.semibold, 0, Paint.Align.CENTER)

    init {
        setWillNotDraw(false); isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false; descendantFocusability = FOCUS_AFTER_DESCENDANTS; visibility = GONE
        addView(field, LayoutParams(500, 56).apply { leftMargin = 89; topMargin = TOP + 133 })
    }

    /** [done] receives the name, or null if cancelled. */
    fun ask(title: String, yes: String, name: String, done: (String?) -> Unit) {
        this.title = title; this.yes = yes; this.done = done; up = true; lit = -1; pressed = -1; visibility = VISIBLE
        field.restyle(); field.setTextColor(0xFF323232.toInt()); field.fill(name); field.requestFocus()
        shown.set(0f); shown.go(1f, 200f, 50)
    }
    fun finish(ok: Boolean) {
        val name = Folders.clean(field.text.toString())
        if (!up || ok && name.isEmpty()) return
        up = false; field.clearFocus(); shown.go(0f, 170f, ease = Swipe::outQuad) { visibility = GONE }; val d = done; done = {}; d(if (ok) name else null)
    }
    private fun on(n: Int) { lit = n; if (n >= 0) mine() else field.requestFocus(); invalidate() }
    private fun mine() { descendantFocusability = FOCUS_BEFORE_DESCENDANTS; requestFocus(); descendantFocusability = FOCUS_AFTER_DESCENDANTS }

    override fun onDraw(c: Canvas) {
        val s = shown.at; if (s <= 0f) return
        c.drawColor(Color.argb((204 * s * s).toInt(), 0, 0, 0))
        val layer = c.saveLayerAlpha(0f, 0f, 720f, 720f, (255 * s).toInt()); val y = TOP.toFloat()
        c.drawRect(50f, y, 670f, y + TALL, shadow)
        c.drawText(title, 75f, y + 62f, head); c.drawText("Enter a name for the folder.", 74f, y + 119f, body)
        fill.color = 0xFFF4F4F4.toInt(); c.drawRect(74f, y + 133, 646f, y + 189, fill)
        if (field.text.isNotEmpty()) {
            val ink = if (pressed == 2) Look.FOCUS else 0xFF323232.toInt()
            fill.style = Paint.Style.STROKE; fill.strokeWidth = 3f; fill.color = ink; c.drawCircle(618f, y + 161, 14.5f, fill)
            c.drawLine(612f, y + 155, 624f, y + 167, fill); c.drawLine(624f, y + 155, 612f, y + 167, fill); fill.style = Paint.Style.FILL
        }
        fill.color = 0xFFE5E5E5.toInt(); c.drawRect(50f, y + 213, 670f, y + TALL, fill)
        for (n in 0..1) {
            val x = 50f + n * 311f; val faded = n == 1 && Folders.clean(field.text.toString()).isEmpty()
            fill.color = if (n == lit) Look.FOCUS else 0xFFF0F0F0.toInt(); c.drawRect(x, y + 215, x + 309f, y + TALL, fill)
            if (n == pressed) { fill.color = 0x1A000000; c.drawRect(x, y + 215, x + 309f, y + TALL, fill) }
            button.color = if (n == lit) Color.WHITE else if (faded) 0xFFA0A0A0.toInt() else 0xFF323232.toInt(); c.drawText(if (n == 0) "Cancel" else yes, x + 154.5f, y + 266f, button)
        }
        c.restoreToCount(layer)
    }

    private fun at(e: MotionEvent) = when { e.y >= TOP + 215 && e.y < TOP + TALL && e.x in 50f..670f -> if (e.x < 360f) 0 else 1; e.y in TOP + 133f..TOP + 189f && e.x in 590f..646f -> 2; else -> -1 }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!up) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> pressed = at(e)
            MotionEvent.ACTION_MOVE -> if (at(e) != pressed) pressed = -1
            MotionEvent.ACTION_UP -> { val n = pressed; pressed = -1; when (n) { 0 -> finish(false); 1 -> finish(true); 2 -> { field.setText(""); on(-1) } } }
            MotionEvent.ACTION_CANCEL -> pressed = -1
        }
        invalidate(); return true
    }
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (!up || code == KeyEvent.KEYCODE_BACK) return super.onKeyDown(code, e)
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> on(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> on(1)
            KeyEvent.KEYCODE_DPAD_UP -> on(-1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0 && lit >= 0) finish(lit == 1)
            else -> return super.onKeyDown(code, e)
        }
        return true
    }
    private companion object { const val TOP = 64; const val TALL = 295f }
}
