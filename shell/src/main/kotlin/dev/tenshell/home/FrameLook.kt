package dev.tenshell.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.TextUtils
import dev.tenshell.ui.Look
import kotlin.math.roundToInt

/** Size and drawing of an Active Frame on the Classic: picture and name strip. */
object FrameLook {
    const val WIDE = 310f; const val HIGH = 255f; const val FOOT = 44f; const val PITCH = 273f
    /** Height of the status bar area cut off the app's picture. */
    const val BAR = 40f
    private const val INK = 0xFF262626.toInt()

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f }
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val name by lazy { Look.text(23f, Look.regular, INK) }
    private val src = Rect(); private val box = RectF()

    fun rect(n: Int, slip: Float) = (49f + n / 2 * PITCH - slip).let { y -> (if (n % 2 == 0) 41f else 370f).let { x -> RectF(x, y, x + WIDE, y + HIGH) } }

    fun draw(c: Canvas, r: RectF, f: Frame, alpha: Float, foot: Float, lit: Boolean) {
        if (lit) {
            fill.color = Look.FOCUS; fill.alpha = a(alpha); c.drawRect(r.left - 1, r.top - 1, r.right + 1, r.bottom + 1, fill)
            line.color = 0xFF398CAD.toInt(); line.alpha = a(alpha); c.drawRect(r.left - 1.5f, r.top - 1.5f, r.right + 1.5f, r.bottom + 1.5f, line)
        }
        val b = f.picture; box.set(r.left, r.top, r.right, r.bottom - FOOT)
        if (b != null && !b.isRecycled) {
            val s = b.width / 720f; val top = (BAR * s).roundToInt()
            src.set(0, top, b.width, (top + b.width * box.height() / box.width()).roundToInt().coerceAtMost(b.height))
            image.alpha = a(alpha); c.drawBitmap(b, src, box, image)
        } else {
            fill.color = Color.BLACK; fill.alpha = a(alpha); c.drawRect(box, fill)
            // Android has no picture of an app after a restart, so its icon is shown.
            f.icon?.takeIf { f.taskId >= 0 }?.let { i -> val x = box.centerX(); val y = box.centerY(); image.alpha = a(alpha); box.set(x - 45f, y - 45f, x + 45f, y + 45f); c.drawBitmap(i, null, box, image); box.set(r.left, r.top, r.right, r.bottom - FOOT) }
        }
        if (lit) { fill.color = Look.FOCUS; fill.alpha = a(alpha * .2f); c.drawRect(box, fill) }
        else { line.color = 0xFFAAAAAA.toInt(); line.alpha = a(alpha * .5f); c.drawRect(r.left + .5f, r.top + .5f, r.right - .5f, r.bottom - .5f, line) }
        if (foot > 0f) foot(c, r.left, r.bottom - FOOT, f.name, f.icon, alpha * foot, lit)
    }

    fun foot(c: Canvas, x: Float, y: Float, title: String, icon: Bitmap?, alpha: Float, lit: Boolean) {
        if (!lit) { fill.color = Color.WHITE; fill.alpha = a(alpha * .95f); c.drawRect(x, y, x + WIDE, y + FOOT, fill) }
        if (icon != null) { box.set(x + 4f, y + 5f, x + 38f, y + 39f); image.alpha = a(alpha); c.drawBitmap(icon, null, box, image) }
        name.color = if (lit) Color.WHITE else INK; name.alpha = a(alpha)
        val t = TextUtils.ellipsize(title, name, 222f, TextUtils.TruncateAt.END)
        c.drawText(t, 0, t.length, x + 43f, y + 30f, name)
        line.color = if (lit) Color.WHITE else 0xFF646464.toInt(); line.alpha = a(alpha); line.strokeWidth = if (lit) 1.4f else 2f
        val cx = x + 287f; val cy = y + 21.5f
        c.drawLine(cx - 8, cy - 8, cx + 8, cy + 8, line); c.drawLine(cx - 8, cy + 8, cx + 8, cy - 8, line)
        line.strokeWidth = 1f
    }

    private fun a(k: Float) = (k.coerceIn(0f, 1f) * 255).roundToInt()
}
