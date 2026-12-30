package dev.tenshell.system

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.View
import dev.tenshell.ui.Look

/** A touch that opens nothing brings BlackBerry's word on how to unlock, and arrows going up, first at the right and then at the left. */
class Hint(context: Context) : View(context) {
    private var from = 0L
    init { visibility = GONE }

    fun show() { val now = SystemClock.uptimeMillis(); if (visibility == VISIBLE && now - from < STAYS) return; from = now; visibility = VISIBLE; invalidate() }
    fun rest() { visibility = GONE }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.MITER; color = Color.WHITE }
    private val word = Look.text(36.4f, Look.regular, Color.BLACK)
    private val i = Look.text(42f, android.graphics.Typeface.create(android.graphics.Typeface.SERIF, android.graphics.Typeface.BOLD_ITALIC), 0xFF6E6A14.toInt(), Paint.Align.CENTER)
    private val arrow = Path()

    override fun onDraw(c: Canvas) {
        val t = (SystemClock.uptimeMillis() - from).toFloat()
        if (t > STAYS + 200) { post(::rest); return }
        arrows(c, t - 90f, 540f); arrows(c, t - 1390f, 180f)
        val k = (t / 400f).coerceAtMost(1f) * (1 - ((t - STAYS) / 200f).coerceAtLeast(0f))
        fill.color = 0xFFF0E72B.toInt(); fill.alpha = (222 * k).toInt(); c.drawRect(26f, 263f, 694f, 457f, fill)
        fill.color = Color.WHITE; fill.alpha = (255 * k).toInt(); c.drawCircle(81f, 318f, 27f, fill)
        i.alpha = fill.alpha; c.drawText("i", 80f, 331f, i)
        word.alpha = fill.alpha
        for ((n, l) in listOf("Swipe up from the bottom edge to", "unlock your device, or press \"U\"", "followed by Enter.").withIndex()) c.drawText(l, 143f, 331.5f + n * 40f, word)
        postInvalidateOnAnimation()
    }

    /** Three, each above and behind the one before, growing as they rise and slow down. */
    private fun arrows(c: Canvas, t: Float, x: Float) {
        if (t < 0f || t > 1100f) return
        val e = (t / 850f).coerceAtMost(1f).let { 1 - (1 - it) * (1 - it) }
        for (n in 0..2) {
            val k = ((t + 40f - 100f * n) / 330f).coerceIn(0f, 1f) * (1 - ((t - 490f - 105f * n) / 230f).coerceIn(0f, 1f))
            if (k <= 0f) continue
            val w = (57f + .0935f * (t - 115f * n)).coerceIn(48f, 97f); val y = 678f - 153f * e - 73f * n
            line.strokeWidth = w * .066f; line.alpha = (255 * k).toInt()
            arrow.rewind(); arrow.moveTo(x - w / 2 + 2f, y + w * .53f - 2f); arrow.lineTo(x, y + 4f); arrow.lineTo(x + w / 2 - 2f, y + w * .53f - 2f); c.drawPath(arrow, line)
        }
    }

    private companion object { const val STAYS = 2650 }
}
