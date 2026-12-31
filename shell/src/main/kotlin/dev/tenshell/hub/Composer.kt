package dev.tenshell.hub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.telephony.SmsMessage
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.widget.FrameLayout
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Field
import dev.tenshell.kit.Page.Companion.FOOT
import dev.tenshell.kit.Page.Companion.W
import dev.tenshell.kit.Type
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import kotlin.math.abs
import kotlin.math.max

/** BlackBerry 10's compose panel above the action bar: a row for each attachment, then the text field. */
class Composer(context: Context, hint: String, private val counts: Boolean, private val out: Out) : FrameLayout(context) {
    interface Out { fun written(); fun grown(); fun sent(); fun up(); fun down(); fun look(b: Bit)
        /** Moves key input back to the page and away from the text field. */
        fun hold() }
    private class Piece(val at: Uri) { var bit: Bit? = null; var shot: Bitmap? = null }
    private var pieces = listOf<Piece>()
    val files get() = pieces.map { it.at }
    val text get() = field.text.toString()
    val empty get() = text.isBlank() && pieces.isEmpty()
    /** An error message shown above the panel. */
    var why: String? = null
        set(w) { if (field != w) { field = w; requestLayout(); invalidate() } }

    val field: Field = Field(context, hint) { count(); out.written() }.apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        maxLines = 5; enter = { out.sent(); true }; way = { code -> arrow(code) }
        setOnFocusChangeListener { _, has -> if (has) { lit = -1; this@Composer.invalidate() } }
    }
    private var left = ""
    private val scroll = Scroll()
    /** The attachment row the trackpad has selected, and whether its remove cross is selected. */
    private var lit = -1; private var cross = false
    val inside get() = field.isFocused || lit >= 0

    private val small = Look.text(20f, Look.regular, 0, Paint.Align.RIGHT); private val name = Look.text(31.7f, Look.regular, 0)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setWillNotDraw(false); clipChildren = false; defaultFocusHighlightEnabled = false
        addView(field, LayoutParams(684, LayoutParams.WRAP_CONTENT).apply { leftMargin = 18 })
    }

    private val room get() = minOf(pieces.size * ROW, 3 * ROW)
    private val head get() = room + if (why != null) 40f else 0f
    override fun onMeasure(w: Int, h: Int) {
        super.onMeasure(w, h); scroll.end = max(0f, pieces.size * ROW - room)
        setMeasuredDimension(W.toInt(), (head + max(38, field.measuredHeight) + 34f).toInt())
    }
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) { val y = height - 17 - max(38, field.measuredHeight); field.layout(18, y, 702, y + field.measuredHeight) }
    override fun onSizeChanged(w: Int, h: Int, a: Int, b: Int) { out.grown() }

    fun put(words: String, files: List<Uri> = emptyList()) { field.fill(words); if (files != this.files) { pieces = emptyList(); files.forEach(::add) }; count(); requestLayout(); invalidate() }
    fun add(u: Uri) {
        if (pieces.any { it.at == u }) return
        val n = Piece(u); pieces = pieces + n; scroll.end = max(0f, pieces.size * ROW - room); scroll.to(scroll.end); requestLayout(); invalidate(); out.written()
        Desk.work.execute { val b = Attached.of(context, u); val s = if (b.shown) Attached.shot(context, b, 160) else null; post { n.bit = b; n.shot = s; invalidate() } }
    }
    private fun away(n: Int) { pieces = pieces.filterIndexed { i, _ -> i != n }; if (pieces.isEmpty()) { lit = -1; field.requestFocus() } else lit = minOf(lit, pieces.size - 1); requestLayout(); invalidate(); out.written() }

    /** The remaining character count of a text message, shown when it is relevant. */
    private fun count() {
        val c = if (!counts || text.isEmpty() || pieces.isNotEmpty()) null else SmsMessage.calculateLength(text, false)
        left = if (c == null || (c[0] < 2 && c[2] > 20)) "" else if (c[0] > 1) "${c[2]} (${c[0]})" else "${c[2]}"
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val colors = Look.colors(context); val bright = colors.bright
        p.color = if (bright) 0xFFF5F5F5.toInt() else 0xFF111111.toInt(); c.drawRect(0f, 0f, W, height.toFloat(), p)
        if (scroll.step(dev.tenshell.system.Below.frame())) postInvalidateOnAnimation()
        if (pieces.isEmpty()) { p.color = if (bright) 0xFFCCCCCC.toInt() else 0xFF323232.toInt(); c.drawRect(0f, 0f, W, 2f, p) }
        c.save(); c.clipRect(0f, 0f, W, room)
        for ((n, x) in pieces.withIndex()) {
            val y = n * ROW - scroll.at; if (y > room || y < -ROW) continue
            val on = n == lit && !cross
            if (on) { p.color = Look.FOCUS; c.drawRect(8f, y + 8f, 612f, y + 72f, p) }
            if (n == lit && cross || n == pressed) { p.color = if (n == lit) Look.FOCUS else if (bright) 0xFFDCDCDC.toInt() else 0x40FFFFFF; c.drawRect(612f, y + 8f, 712f, y + 72f, p) }
            val ink = if (on) Color.WHITE else colors.text; val s = x.shot; val b = x.bit
            if (s != null) Type.face(c, s, 8f, y + 8f, 64f) else Look.icon(c, b?.icon ?: "image", 40f, y + 40f, 52f, if (on) Color.WHITE else colors.second)
            if (b != null) { name.color = ink; val t = Look.short(b.name, name, 500f); c.drawText(t, 0, t.length, 88f, y + 51f, name) }
            Look.icon(c, "x-bold", 662f, y + 40f, 28f, if (n == lit && cross) Color.WHITE else colors.text)
            p.color = 0xFF414141.toInt(); if (n == 0) c.drawRect(0f, y, W, y + 1f, p); c.drawRect(0f, y + ROW - 1f, W, y + ROW, p)
        }
        c.restore()
        why?.let { small.textAlign = Paint.Align.LEFT; small.textSize = 27.7f; small.color = 0xFFE8302F.toInt(); c.drawText(it, 18f, room + 34f, small); small.textAlign = Paint.Align.RIGHT; small.textSize = 20f }
        if (left.isNotEmpty()) { small.color = colors.second; c.drawText(left, 704f, head + 17f, small) }
    }

    // ---- Touch

    private val speed = VelocityTracker.obtain(); private var y0 = 0f; private var last = 0f; private var drags = false; private var pressed = -1
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val n = if (e.y < room) ((e.y + scroll.at) / ROW).toInt().takeIf { it in pieces.indices } ?: -1 else -1
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear(); speed.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { y0 = e.y; last = e.y; drags = false; scroll.grab(); pressed = if (e.x > 612f) n else -1; lit = -1 }
            MotionEvent.ACTION_MOVE -> { if (!drags && abs(e.y - y0) > 12 && scroll.end > 0f) { drags = true; pressed = -1; last = e.y }; if (drags) { scroll.drag(e.y - last); last = e.y } }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val was = pressed; pressed = -1
                if (drags) { speed.computeCurrentVelocity(1000); scroll.release(-speed.yVelocity, System.nanoTime()) }
                else if (e.actionMasked == MotionEvent.ACTION_UP) if (n < 0) field.requestFocus() else if (was == n) away(n) else pieces[n].bit?.let(out::look)
            }
        }
        invalidate(); return true
    }

    // ---- Trackpad and keys

    fun enter() { lit = -1; field.requestFocus(); invalidate() }
    fun leave() { lit = -1; invalidate() }
    private fun stand(n: Int) { lit = n; if (n * ROW < scroll.at) scroll.to(n * ROW) else if ((n + 1) * ROW > scroll.at + room) scroll.to((n + 1) * ROW - room); out.grown(); invalidate() }
    private fun arrow(code: Int): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> if (pieces.isNotEmpty()) { cross = false; out.hold(); stand(pieces.size - 1) } else out.up()
            KeyEvent.KEYCODE_DPAD_DOWN -> out.down()
            else -> return false
        }
        return true
    }
    /** Handles keys while [inside]. */
    fun key(code: Int, e: KeyEvent): Boolean {
        if (lit < 0) return when {
            code == KeyEvent.KEYCODE_DPAD_CENTER -> true
            code != KeyEvent.KEYCODE_DPAD_UP && code != KeyEvent.KEYCODE_DPAD_DOWN -> false
            field.layout.let { l -> l != null && l.getLineForOffset(field.selectionStart.coerceAtLeast(0)) != if (code == KeyEvent.KEYCODE_DPAD_UP) 0 else l.lineCount - 1 } -> false
            else -> arrow(code)
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> if (lit > 0) stand(lit - 1) else { lit = -1; out.up() }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (lit < pieces.size - 1) stand(lit + 1) else enter()
            KeyEvent.KEYCODE_DPAD_LEFT -> cross = false
            KeyEvent.KEYCODE_DPAD_RIGHT -> cross = true
            KeyEvent.KEYCODE_DEL -> away(lit)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) if (cross) away(lit) else pieces[lit].bit?.let(out::look)
            else -> { if (e.unicodeChar < 32) return false; enter(); return field.dispatchKeyEvent(e) }
        }
        invalidate(); return true
    }

    fun restyle() { field.restyle(); invalidate() }
    private companion object { const val ROW = 80f }
}
