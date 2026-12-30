package dev.tenshell.people

import android.graphics.Canvas
import android.graphics.Color
import dev.tenshell.kit.Act
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.ui.Look
import kotlin.math.roundToInt

/** Someone in a list: the picture against the edge, the name, where they work. */
class PersonRow(private val book: Book, val who: Person, private val opened: Boolean = false, override val ticks: Boolean = true, private val hit: IntRange? = null, private val held: () -> List<Act>, private val go: () -> Unit) : Row("p${who.id}", (94f * Type.k).roundToInt().toFloat()) {
    override val name get() = who.name
    override fun acts() = held()
    override fun open() = go()
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val size = tall - 4f; val k = Type.k; val bright = l.colors.bright
        if (opened && !lit) { l.paint.color = if (bright) 0xFFD5E9EF.toInt() else 0xFF14323E.toInt(); c.drawRect(size, y, 720f, y + tall - 2f, l.paint) }
        val face = book.face(who) { l.invalidate() }
        if (face != null) Type.face(c, face, 0f, y, size) else Type.figure(c, 0f, y, size, bright)
        Type.name.typeface = Look.regular; Type.name.color = if (lit) Color.WHITE else l.colors.text
        val room = 700f - size - 10f; val x = size + 10f
        val line = if (who.company.isEmpty()) y + tall / 2 + 10f * k else y + 42f * k
        written(c, Look.short(who.name, Type.name, room), x, line, Type.name, hit, lit)
        if (who.company.isNotEmpty()) { Type.text.color = if (lit) 0xD0FFFFFF.toInt() else l.colors.second; val s = Look.short(who.company, Type.text, room); c.drawText(s, 0, s.length, x, y + 78f * k, Type.text) }
    }
}

/** The way to a new one, over all there are. */
class NewRow(private val go: () -> Unit) : Row("new", (94f * Type.k).roundToInt().toFloat()) {
    override val name = "New Contact"
    override fun open() = go()
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) { Look.icon(c, "user-plus-fill", 45f, y + 45f, 52f, if (lit) Color.WHITE else Look.ACCENT); Type.name.typeface = Look.regular; Type.name.color = if (lit) Color.WHITE else l.colors.text; c.drawText(name, tall + 6f, y + tall / 2 + 10f * Type.k, Type.name) }
}

/** What an opened row shows under it: its page, and a line for each number. */
class UnderRow(key: String, private val icon: String, override val name: String, override val about: String, private val held: () -> List<Act> = { emptyList() }, private val go: () -> Unit) : Row(key, (88f * Type.k).roundToInt().toFloat()) {
    override val own get() = true
    override fun open() = go()
    override fun acts() = held()
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val bright = l.colors.bright; val k = Type.k
        l.paint.color = if (lit || l.presses(key)) Look.FOCUS else if (bright) 0xFFDADADA.toInt() else 0xFF666666.toInt(); c.drawRect(0f, y, 720f, y + tall - 2f, l.paint)
        l.paint.color = if (bright) 0xFFC0C0C0.toInt() else 0xFF7D7D7D.toInt(); c.drawRect(0f, y + tall - 2f, 720f, y + tall, l.paint)
        val on = lit || l.presses(key); val ink = if (on) Color.WHITE else l.colors.text
        Look.icon(c, icon, 48f, y + tall / 2 - 1f, 48f, ink)
        Type.name.typeface = Look.regular; Type.name.color = ink
        val s = Look.short(name, Type.name, 590f); c.drawText(s, 0, s.length, 112f, if (about.isEmpty()) y + tall / 2 + 11f * k else y + 39f * k, Type.name)
        if (about.isNotEmpty()) { Type.text.color = if (on) 0xD0FFFFFF.toInt() else if (bright) 0xFF646464.toInt() else 0xFFC8C8C8.toInt(); c.drawText(about, 112f, y + 74f * k, Type.text) }
    }
}

/** Words with the part that was typed in the accent. */
fun written(c: Canvas, s: CharSequence, x: Float, y: Float, p: android.text.TextPaint, hit: IntRange?, lit: Boolean) {
    if (hit == null || lit || hit.last >= s.length) { c.drawText(s, 0, s.length, x, y, p); return }
    val ink = p.color; var at = x
    c.drawText(s, 0, hit.first, at, y, p); at += p.measureText(s, 0, hit.first)
    p.color = Look.ACCENT; c.drawText(s, hit.first, hit.last + 1, at, y, p); at += p.measureText(s, hit.first, hit.last + 1)
    p.color = ink; c.drawText(s, hit.last + 1, s.length, at, y, p)
}
