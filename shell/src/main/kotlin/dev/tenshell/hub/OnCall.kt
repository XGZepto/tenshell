package dev.tenshell.hub

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.tenshell.kit.Act
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Page.Companion.W
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.phone.Dial
import dev.tenshell.phone.Lines
import dev.tenshell.ui.Look

/** The current call, shown first in the Hub. Opening it returns to the call. */
class OnCall(private val context: Context) : Row("oncall", 88f * Type.k) {
    private val who = Lines.front?.let { Lines.who(it).title } ?: "Call"
    override val name get() = who
    override val about get() = "Active call"
    override fun open() = Lines.show(context)
    override fun acts() = listOf(Act("Open", "phone", "O") { open() }, Act(if (Lines.muted) "Unmute" else "Mute", "microphone-slash") { Lines.mute(!Lines.muted) }, Act("End Call", "phone-x", last = true) { Lines.end() })
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val p = l.paint; val base = y + tall / 2 + 11f * Type.k
        Look.icon(c, "phone-fill", 49f, y + tall / 2 - 1f, 52f, if (lit) Color.WHITE else Dial.GREEN)
        val t = Lines.since; val right = if (Lines.held) "On hold" else if (t > 0) Lines.time((System.currentTimeMillis() - t) / 1000) else "Calling"
        side.color = if (lit) Color.WHITE else l.colors.second; c.drawText(right, 700f, base, side)
        big.color = if (lit) Color.WHITE else l.colors.text; Look.short(who, big, 590f - side.measureText(right)).let { c.drawText(it, 0, it.length, 94f, base, big) }
        p.color = l.colors.bandRule; c.drawRect(0f, y + tall - 2f, W, y + tall, p)
        if (t > 0 && !Lines.held) l.postInvalidateDelayed(1000 - (System.currentTimeMillis() - t) % 1000)
    }
    private companion object { val big = Look.words(34f, Look.regular, 0); val side = Look.words(26f, Look.regular, 0, Paint.Align.RIGHT) }
}
