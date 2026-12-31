package dev.tenshell.typing

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import dev.tenshell.kit.Glide
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look

/** BB10's list of the languages, while Alt is held and Enter goes through them. White in both themes, as its dialogs. A tap takes one; beside them, none: [chosen] is told -1. */
class Tongues(context: Context, private val chosen: (Int) -> Unit) : View(context) {
    private var names = listOf<String>(); private var lit = 0
    private val shown: Glide = Glide { faded() }
    private fun faded() { val v = if (shown.at > 0f || shown.to > 0f) VISIBLE else GONE; if (visibility != v) visibility = v; invalidate() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; setShadowLayer(22f, 0f, 6f, 0x47000000) }
    private val word = Look.text(37f, Look.regular, INK)
    init { visibility = GONE }

    fun show(names: List<String>, lit: Int) { this.names = names; this.lit = lit; if (shown.to != 1f) shown.go(1f, 200f, 50); invalidate() }
    fun leave() { if (shown.to != 0f) shown.go(0f, 170f, ease = Swipe::outQuad) }

    /** From the moment it is asked for, not from when it is first seen. */
    val up get() = shown.to != 0f

    private fun row(e: MotionEvent): Int { val y = e.y - (720f - names.size * ROW) / 2; return if (e.x in 50f..670f && y >= 0 && y < names.size * ROW) (y / ROW).toInt() else -1 }
    private var under = -1
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!up) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { under = row(e); if (under >= 0) { lit = under; invalidate() } }
            MotionEvent.ACTION_UP -> if (row(e) == under) chosen(under)
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val s = shown.at
        if (s <= 0f) return
        c.drawColor(Color.argb((204 * s * s).toInt(), 0, 0, 0))
        val tall = names.size * ROW; val top = (720f - tall) / 2
        val layer = c.saveLayerAlpha(0f, 0f, 720f, 720f, (255 * s).toInt())
        if (shown.to == 1f) c.scale(.7f + .3f * s, .7f + .3f * s, 360f, 360f)
        c.drawRect(50f, top, 670f, top + tall, card)
        for ((n, w) in names.withIndex()) {
            val y = top + n * ROW
            if (n == lit) { fill.color = Look.FOCUS; c.drawRect(50f, y, 670f, y + ROW, fill) }
            else if (n > 0 && n - 1 != lit) { fill.color = 0xFFE5E5E5.toInt(); c.drawRect(50f, y - 1, 670f, y + 1, fill) }
            word.color = if (n == lit) Color.WHITE else INK; c.drawText(w, 74f, y + 57f, word)
        }
        c.restoreToCount(layer)
    }
    private companion object { const val ROW = 88f; const val INK = 0xFF262626.toInt() }
}
