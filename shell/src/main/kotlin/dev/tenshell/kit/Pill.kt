package dev.tenshell.kit

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.tenshell.ui.Look

private val DEEP = 0xFF087099.toInt()

/** BlackBerry 10's switch, 96 px wide around [at]. [knob] and [t] go from 0 for off to 1 for on. */
fun pill(c: Canvas, p: Paint, at: Float, mid: Float, knob: Float, t: Float, lit: Boolean, press: Boolean, bright: Boolean) {
    // With trackpad focus the pill is darker and the knob has a halo.
    p.color = Look.mix(if (bright) (if (lit) 0xFF909090 else 0xFFCCCCCC).toInt() else (if (lit) 0xFF383838 else 0xFF4A4A4A).toInt(), if (lit) DEEP else Look.ACCENT, t)
    c.drawRoundRect(at - 48f, mid - 28f, at + 48f, mid + 28f, 28f, 28f, p)
    val x = at - 20f + 40f * knob
    if (lit) { p.color = Look.fade(DEEP, .5f); c.drawCircle(x, mid, 41f, p) } else if (press) { p.color = if (bright) 0x26000000 else 0x26FFFFFF; c.drawCircle(x, mid, 41f, p) }
    p.color = Color.WHITE; c.drawCircle(x, mid, 22f, p)
    p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = Look.fade(0xFF989898.toInt(), 1f - t); c.drawCircle(x, mid, 7f, p); p.style = Paint.Style.FILL
    p.color = Look.fade(Look.FOCUS, t); c.drawRect(x - 1f, mid - 8f, x + 1f, mid + 8f, p)
}
