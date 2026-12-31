package dev.tenshell.hub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import dev.tenshell.home.HomeActivity
import dev.tenshell.system.Swipe

/** The dark layer between the Hub and the home screen. */
class HubShade(context: Context) : View(context) {
    private var dim = 0f
    private var on = false; private var at = 0L
    private val fill = Paint(); private val shadow = Paint()
    fun dim(to: Float) { if (dim != to) { dim = to; invalidate() } }
    /** Shades the Hub while the home screen is shifted aside, most at the sides and a little at the bottom. */
    fun shade(yes: Boolean) { if (on != yes) { on = yes; at = System.nanoTime() / 1_000_000; invalidate() } }

    override fun onDraw(c: Canvas) {
        if (dim > 0f) { fill.color = ink(dim, 1f); c.drawRect(0f, 0f, 720f, 720f, fill) }
        val t = ((System.nanoTime() / 1_000_000 - at) / 200f).coerceIn(0f, 1f); val k = Swipe.outQuad(t).let { if (on) it else 1 - it }
        if (t < 1f || on) postInvalidateOnAnimation()
        if (k <= 0f) return
        val w = HomeActivity.view?.translationX?.takeIf { it > 0f } ?: 720f
        fill.color = ink(.04f, k); c.drawRect(0f, 0f, w, 720f, fill)
        shadow.shader = LinearGradient(0f, 0f, w, 0f, intArrayOf(ink(.28f, k), 0, 0, ink(.28f, k)), floatArrayOf(0f, .3f, .7f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, 720f, shadow)
        shadow.shader = LinearGradient(0f, 432f, 0f, 720f, 0, ink(.12f, k), Shader.TileMode.CLAMP); c.drawRect(0f, 432f, w, 720f, shadow)
    }
    private fun ink(a: Float, k: Float) = Color.argb((a * k * 255).toInt(), 0, 0, 0)
}
