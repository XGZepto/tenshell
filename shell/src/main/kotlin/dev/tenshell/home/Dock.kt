package dev.tenshell.home

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.PathParser
import dev.tenshell.ui.Look
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/** BB10's action bar on home: the Hub at the left, the camera at the right, a mark for each page between them, 54 px off the foot. */
class Dock {
    /** Where the trackpad stands: 0 the Hub, 1 the marks as one, 2 the camera. */
    var at = 0
    /** Pressed on the marks: left and right turn the pages. */
    var entered = false

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val number = Look.text(20f, Look.semibold, 0xFF191919.toInt(), Paint.Align.CENTER)
    private val box = RectF()
    private var front = Int.MIN_VALUE
    private var turned = LongArray(0)

    fun x(n: Int) = when (n) { 0 -> 70f; 1 -> 360f; else -> 650f }
    /** The mark under the finger, or -1. */
    fun mark(x: Float, pages: Int) = ((x - (360f - pages * 30f)) / 60f).let { if (it < 0f || it >= pages) -1 else it.toInt() }

    private fun shape(c: Canvas, p: Path, x: Float, y: Float, w: Float, h: Float, k: Float, color: Int, alpha: Float) {
        c.save(); c.translate(x, y); c.scale(k, k); c.translate(-w / 2, -h / 2)
        paint.style = Paint.Style.FILL; paint.color = color; paint.alpha = (alpha * 255).toInt(); c.drawPath(p, paint); c.restore()
    }

    /** True while a mark still turns. */
    fun draw(c: Canvas, pages: Int, page: Int, news: Boolean, shown: Float, lit: Boolean): Boolean {
        val now = SystemClock.uptimeMillis()
        if (turned.size != pages) { turned = LongArray(pages); front = page }
        if (front != page) { for (i in intArrayOf(front, page)) if (i in 0 until pages) turned[i] = now; front = page }
        if (lit && !entered) {
            if (at == 1) box.set(140f, 612f, 580f, 720f) else box.set(x(at) - 54f, 612f, x(at) + 54f, 720f)
            paint.style = Paint.Style.FILL; paint.color = FOCUS; c.drawRect(box, paint)
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 1f; paint.color = EDGE; c.drawRect(box, paint)
        }
        shape(c, HUB, 70f, Y, 56f, 54f, 1f, INK, 1f)
        shape(c, CAMERA, 650f, Y - 4f, 52f, 40f, 1f, INK, 1f)
        if (news) {
            paint.style = Paint.Style.FILL; paint.color = 0xFFE8302F.toInt(); c.drawCircle(97f, Y - 27f, 12f, paint)
            paint.color = Color.WHITE
            for (i in 0 until 5) { c.save(); c.rotate(i * 72f, 97f, Y - 27f); c.drawRect(95.8f, Y - 35f, 98.2f, Y - 27f, paint); c.restore() }
        }
        if (shown <= 0f) return false
        var turning = false
        for (i in 0 until pages) {
            val t = ((now - turned[i]) / 200f).coerceIn(0f, 1f); if (t < 1f) turning = true
            val e = (1 - cos(t * PI.toFloat())) / 2; val out = if (i == page) e else 1 - e
            val x = 360f + (i - (pages - 1) / 2f) * 60f
            if (lit && entered && i == page) { paint.style = Paint.Style.FILL; paint.color = FOCUS; c.drawCircle(x, Y, 27f, paint) }
            if (i < 2) {
                val p = if (i == 0) MAIL else HOUSE; val w = if (i == 0) 16f else 14f; val h = if (i == 0) 12f else 14f; val k = 1 + .57f * out
                shape(c, p, x, Y, w, h, k, INK, shown); if (out > 0f) shape(c, p, x, Y, w, h, k * .62f, FRONT, shown * out)
            } else {
                paint.style = Paint.Style.FILL; paint.color = INK; paint.alpha = (shown * 255).toInt(); c.drawCircle(x, Y, 6f * (1 + out), paint)
                if (out > 0f) {
                    paint.color = FRONT; paint.alpha = (shown * out * 255).toInt(); c.drawCircle(x, Y, 6f * (1 + out) * .58f, paint)
                    c.save(); c.translate(x, Y); c.scale(.5f + out / 2, .5f + out / 2); number.alpha = (shown * out * 255).toInt(); c.drawText("${i - 1}", 0f, 7f, number); c.restore()
                }
            }
        }
        return turning
    }

    fun nearest(x: Float) = (0..2).minBy { abs(x(it) - x) }

    private companion object {
        const val Y = 666f
        const val INK = 0xFFE6E6E6.toInt(); const val FRONT = 0xFFFDFDFD.toInt()
        const val FOCUS = 0xB3087099.toInt(); const val EDGE = 0xBF398CAD.toInt()
        fun path(d: String): Path = PathParser.createPathFromPathData(d).apply { fillType = Path.FillType.EVEN_ODD }
        val HUB = path("M12 0H54Q56 0 56 2V5L33 18.5L10 5V2Q10 0 12 0Z M10 9L33 22.5L56 9V31Q56 33 54 33H12Q10 33 10 31Z M2 6H7V33Q7 36.5 10.5 36.5H52V41Q52 43 50 43H21L9 54V43H2Q0 43 0 41V8Q0 6 2 6Z")
        val CAMERA = path("M3 4H49Q52 4 52 7V37Q52 40 49 40H3Q0 40 0 37V7Q0 4 3 4Z M13.5 22A12.5 12.5 0 1 0 38.5 22A12.5 12.5 0 1 0 13.5 22Z M15 22A11 11 0 1 0 37 22A11 11 0 1 0 15 22Z M18 22A8 8 0 1 0 34 22A8 8 0 1 0 18 22Z M41 8H49V12.5H41Z M6.5 2.5Q6.5 0 9 0H13Q15.5 0 15.5 2.5Z")
        val MAIL = path("M0 0H16V1.6L8 6.2L0 1.6Z M0 3.2L8 7.8L16 3.2V12H0Z")
        val HOUSE = path("M7 0L14 6V14H9.6V9H4.4V14H0V6Z")
    }
}
