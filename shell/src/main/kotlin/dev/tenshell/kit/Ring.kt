package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look
import kotlin.math.abs
import kotlin.math.hypot

/** BB10's ring about the cursor: a press on either half steps a letter, a drag takes the cursor along, its foot has the menu. */
class Ring(context: Context) : View(context) {
    private var field: Field? = null
    private val shown = Glide { invalidate() }; private val arrows = Glide { invalidate() }; private val x = Glide { invalidate() }
    private var y = 0f
    private var side = 0; private var dragging = false; private var pressed = false
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val rim = Paint(Paint.ANTI_ALIAS_FLAG); private val path = Path()
    private val leave = Runnable { go() }; private val still = Runnable { side = 0; invalidate() }

    fun about(f: Field) {
        val c = f.cursor() ?: return; field = f; x.set(c[0]); y = c[1]; side = 0; dragging = false
        if (shown.to != 1f) { shown.go(1f, 120f, ease = Swipe::outQuad); arrows.set(0f); arrows.go(1f, 120f, 285) }
        linger()
    }
    /** Gone at once: something is typed, or it was left alone. */
    fun go() { if (shown.to == 0f) return; removeCallbacks(leave); field = null; shown.set(0f); arrows.set(0f); dragging = false; pressed = false }
    private fun linger() { removeCallbacks(leave); postDelayed(leave, 1700) }

    override fun onDraw(c: Canvas) {
        val s = shown.at; if (s <= 0f) return
        if (!dragging) field?.cursor()?.let { y = it[1] }
        val r = (if (pressed && !dragging) 93f else 82.5f + 14.5f * s) - 1.5f; val cx = x.at; val hot = dragging
        val layer = if (s < 1f) c.saveLayerAlpha(0f, 0f, 720f, 720f, (255 * s).toInt()) else c.save()
        val bright = Look.colors(context).bright
        // In the dark the line is pale and glows a little outward.
        if (!bright) { rim.shader = RadialGradient(cx, y, r + 14, intArrayOf(0, 0, 0x1EFFFFFF, 0), floatArrayOf(0f, r / (r + 14), (r + 4) / (r + 14), 1f), Shader.TileMode.CLAMP); c.drawCircle(cx, y, r + 14, rim) }
        rim.shader = RadialGradient(cx, y, r, if (bright) intArrayOf(0, 0x05000000, 0x1F000000) else intArrayOf(0, 0x05FFFFFF, 0x14FFFFFF), floatArrayOf(.55f, .8f, 1f), Shader.TileMode.CLAMP); c.drawCircle(cx, y, r, rim)
        fill.color = if (hot) Look.ACCENT else if (bright) 0xFF646464.toInt() else 0xFF5F5F5F.toInt(); path.rewind(); path.addRoundRect(cx - 29.5f, y + r - 1, cx + 29.5f, y + r + 37, floatArrayOf(0f, 0f, 0f, 0f, 17f, 17f, 17f, 17f), Path.Direction.CW); c.drawPath(path, fill)
        fill.color = Color.WHITE; for (i in 0..2) c.drawRect(cx - 11.5f, y + r + 9.5f + i * 6, cx + 11.5f, y + r + 12.5f + i * 6, fill)
        // A pale line just inside the dark one.
        if (bright) { line.strokeWidth = 2f; line.color = 0x99FFFFFF.toInt(); c.drawCircle(cx, y, r - 2.5f, line) }
        line.strokeWidth = if (hot) 5f else 3f; line.color = if (hot) Look.ACCENT else if (bright) 0xFF333333.toInt() else 0xFFE3E3E3.toInt(); c.drawCircle(cx, y, if (hot) r - 1 else r, line)
        if (side != 0) { line.strokeWidth = 8f; line.color = 0xA80092CC.toInt(); val i = r - 7.5f; c.drawArc(cx - i, y - i, cx + i, y + i, if (side > 0) -70f else 110f, 140f, false, line) }
        else if (!hot && arrows.at > 0) for (d in intArrayOf(-1, 1)) {
            val tip = cx + d * (r - 20); path.rewind(); path.moveTo(tip - d * 13, y - 13); path.lineTo(tip, y); path.lineTo(tip - d * 13, y + 13)
            line.strokeCap = Paint.Cap.ROUND; line.strokeJoin = Paint.Join.ROUND
            line.strokeWidth = 13f; line.color = Look.fade(0x80333333.toInt(), arrows.at); c.drawPath(path, line)
            line.strokeWidth = 10f; line.color = Look.fade(Color.WHITE, arrows.at); c.drawPath(path, line); line.strokeWidth = 6f; line.color = Look.fade(0xFF0E7BA5.toInt(), arrows.at); c.drawPath(path, line); line.strokeCap = Paint.Cap.BUTT
        }
        c.restoreToCount(layer)
    }

    private var x0 = 0f; private var y0 = 0f; private var dx = 0f; private var dy = 0f
    private fun foot(e: MotionEvent) = abs(e.x - x.at) < 36 && e.y > y + 90 && e.y < y + 146
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val f = field
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (f == null || hypot(e.x - x.at, e.y - y) > 100 && !foot(e)) { go(); return false }
                removeCallbacks(leave); pressed = true; x0 = e.x; y0 = e.y; dx = e.x - x.at; dy = e.y - y
            }
            MotionEvent.ACTION_MOVE -> if (f != null) {
                if (!dragging && hypot(e.x - x0, e.y - y0) > 12) { dragging = true; side = 0; parent.requestDisallowInterceptTouchEvent(true) }
                if (dragging) { x.set(e.x - dx); y = e.y - dy; f.cursorTo(x.at, y) }
            }
            MotionEvent.ACTION_UP -> if (f != null) {
                pressed = false
                if (dragging) { dragging = false; f.cursor()?.let { y = it[1]; x.go(it[0], 100f) } }
                else if (foot(e)) { go(); f.menu(); return true }
                else {
                    val d = if (e.x >= x.at) 1 else -1; val n = (f.selectionStart + d).coerceIn(0, f.length()); f.setSelection(n); side = d; removeCallbacks(still); postDelayed(still, 250)
                    f.cursor()?.let { y = it[1]; x.go(it[0], 100f) }
                }
                linger()
            }
            MotionEvent.ACTION_CANCEL -> { pressed = false; dragging = false; linger() }
        }
        invalidate(); return true
    }
}
