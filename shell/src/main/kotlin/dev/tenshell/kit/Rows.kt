package dev.tenshell.kit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import dev.tenshell.kit.Page.Companion.W
import dev.tenshell.ui.Look
import kotlin.math.max
import kotlin.math.roundToInt

/** A list row. */
abstract class Row(val key: String, val tall: Float) {
    open val lights get() = true
    /** Rows of one kind have the same cells, so the trackpad stays in one column. */
    open val kind: Any get() = javaClass
    /** Stays at the top while the rows under it scroll. */
    open val stays get() = !lights
    /** The row draws its own pressed and focused background. */
    open val own get() = false
    open val name = ""
    open val about = ""
    abstract fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean)
    open fun open() {}
    /** The long press menu. Empty means none. */
    open fun acts(): List<Act> = emptyList()
    /** Separately clickable cells at the right. */
    open val cells get() = emptyList<Act>()
    /** The clickable cell at the left, used for the picture. */
    open val left: Act? get() = null
    /** Whether the row itself can be focused, not only its cells. */
    open val whole get() = true
    /** The cell the trackpad focuses first, or -1 for the row. */
    open val start get() = -1
    /** The cell at [x] from the row's left edge. */
    open fun cellAt(x: Float): Act? = cells.asReversed().getOrNull(((W - x) / Item.CELL).toInt())
    open val ticks get() = false
    /** The row is a line of a grid, where each cell is an item of its own. [keys]: the items in the row. */
    open val grid get() = false
    open val keys get() = listOf(key)
}

/** A header for a day, letter or section. */
class Band(private val words: String, private val held: () -> List<Act> = { emptyList() }) : Row("band $words", (40f * Type.k).roundToInt().toFloat()) {
    override val lights get() = false
    override val name get() = words
    override fun acts() = held()
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        l.paint.color = if (lit) 0xFF217EA3.toInt() else l.colors.surface; c.drawRect(0f, y, W, y + tall - 3f, l.paint)
        Type.band.color = if (lit) Color.WHITE else l.colors.second; c.drawText(words, 18f, y + 28f * Type.k, Type.band)
        l.paint.color = l.colors.bandRule; c.drawRect(0f, y + tall - 3f, W, y + tall, l.paint)
    }
}

/** BlackBerry 10 two line row with an icon, name, time and text. */
open class Item(
    key: String, val icon: String, private val ink: Int, override val name: String, override val about: String, private val time: String = "",
    private val bold: Boolean = false, private val face: Bitmap? = null, private val colour: Int = 0, private val marks: List<String> = emptyList(),
    private val count: Int = 0, override val cells: List<Act> = emptyList(), override val ticks: Boolean = true, private val alert: Boolean = false, private val glyph: Bitmap? = null,
    private val held: () -> List<Act> = { emptyList() }, private val go: () -> Unit = {},
) : Row(key, (88f * Type.k).roundToInt().toFloat()) {
    override fun open() = go()
    override fun acts() = held()

    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val p = l.paint; val k = Type.k; val text = if (lit) Color.WHITE else l.colors.text; val soft = if (lit) 0xD0FFFFFF.toInt() else l.colors.second
        if (colour != 0) { p.color = colour; c.drawRect(0f, y, 7f, y + tall - 2f, p) }
        if (face != null) Type.face(c, face, 12f, y + (tall - 72f) / 2, 72f) else if (glyph != null) Look.glyph(c, glyph, 49f, y + tall / 2 - 1f, 64f, if (lit) Color.WHITE else ink) else Look.icon(c, icon, 49f, y + tall / 2 - 1f, 52f, if (lit) Color.WHITE else ink)
        val cells = if (l.choosing) emptyList() else cells
        var end = W - 20f
        for (a in cells.asReversed()) {
            val x = end - CELL + 20f
            p.color = if (lit) 0x40FFFFFF else l.colors.bandRule; c.drawRect(x, y + 18f, x + 1f, y + tall - 20f, p)
            if (l.pressedCell === a) { p.color = if (l.colors.bright) 0x1A000000 else 0x26FFFFFF; c.drawRect(x + 1f, y, x + CELL, y + tall - 2f, p) }
            val on = l.lights(a); if (on) { p.color = Look.FOCUS; c.drawRect(x + 1f, y, x + CELL, y + tall - 2f, p) }
            Look.icon(c, a.icon, x + CELL / 2, y + tall / 2 - 12f, 40f, if (lit || on) Color.WHITE else Look.ACCENT)
            Type.small.color = if (on) 0xD0FFFFFF.toInt() else soft; c.drawText(a.name, x + CELL / 2, y + tall - 14f, Type.small)
            end = x - 12f
        }
        Type.time.color = soft; if (time.isNotEmpty() && cells.isEmpty()) c.drawText(time, 700f, y + 38f * k, Type.time)
        val room = end - 94f - (if (time.isNotEmpty() && cells.isEmpty()) Type.time.measureText(time) + 16f else 0f)
        Type.name.typeface = if (bold) Look.semibold else Look.regular; Type.name.color = if (alert && !lit) RED else text
        val more = if (count > 1) " ($count)" else ""
        Type.text.color = soft
        val t = Look.short(name, Type.name, room - if (more.isEmpty()) 0f else Type.text.measureText(more))
        val line = if (about.isEmpty()) y + tall / 2 + 11f * k else y + 39f * k
        c.drawText(t, 0, t.length, 94f, line, Type.name)
        if (more.isNotEmpty()) c.drawText(more, 94f + Type.name.measureText(t, 0, t.length), line, Type.text)
        var right = end
        if (cells.isEmpty()) for (m in marks) { Look.icon(c, m, right - 16f, y + 64f * k, 32f, soft); right -= 38f }
        Type.text.color = if (alert && !lit) RED else soft
        val s = Look.short(about, Type.text, right - 94f); c.drawText(s, 0, s.length, 94f, y + 74f * k, Type.text)
    }

    companion object { const val CELL = 122f; const val RED = 0xFFEC5050.toInt() }
}

/** List text styles. Text and row height grow with the Font Size. */
object Type {
    val k = max(1f, Look.scale)
    val band = Look.words(24f, Look.semibold, 0)
    val name = Look.words(36f, Look.regular, 0)
    val text = Look.words(28f, Look.light, 0)
    val time = Look.words(24f, Look.regular, 0, Paint.Align.RIGHT)
    val small = Look.text(19f, Look.regular, 0, Paint.Align.CENTER)
    /** Draws a placeholder figure for a missing photo. */
    fun figure(c: Canvas, x: Float, y: Float, size: Float, bright: Boolean, tall: Float = size, ground: Int = if (bright) 0xFFD5D5D5.toInt() else 0xFF141414.toInt()) {
        c.save(); c.clipRect(x, y, x + size, y + tall); if (ground != 0) c.drawColor(ground)
        shape.color = if (bright) 0xFF888888.toInt() else 0xFF3C3C3C.toInt()
        val s = minOf(size, tall); c.translate(x + (size - s) / 2, y + tall - s); c.scale(s, s); c.drawPath(someone, shape); c.restore()
    }
    private val shape = Paint(Paint.ANTI_ALIAS_FLAG)
    /** A head and shoulders shape in a 1 by 1 square. */
    val someone = android.graphics.Path().apply {
        moveTo(.5f, .1f); cubicTo(.65f, .1f, .7f, .21f, .7f, .36f); cubicTo(.7f, .52f, .59f, .64f, .5f, .64f); cubicTo(.41f, .64f, .3f, .52f, .3f, .36f); cubicTo(.3f, .21f, .35f, .1f, .5f, .1f); close()
        moveTo(.06f, .94f); cubicTo(.08f, .83f, .12f, .79f, .2f, .76f); lineTo(.38f, .67f); lineTo(.5f, .75f); lineTo(.62f, .67f); lineTo(.8f, .76f); cubicTo(.88f, .79f, .92f, .83f, .94f, .94f); close()
    }
    private val image = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val from = Rect(); private val to = RectF()

    /** Draws a picture cropped to fill the box. */
    fun face(c: Canvas, b: Bitmap, x: Float, y: Float, size: Float, tall: Float = size) {
        val w = b.width.toFloat(); val h = b.height.toFloat(); val s = minOf(w / size, h / tall)
        from.set(((w - size * s) / 2).toInt(), ((h - tall * s) / 2).toInt(), ((w + size * s) / 2).toInt(), ((h + tall * s) / 2).toInt())
        to.set(x, y, x + size, y + tall); c.drawBitmap(b, from, to, image)
    }
}
