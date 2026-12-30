package dev.tenshell.mail

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.Html
import android.text.InputType
import android.text.StaticLayout
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import dev.tenshell.hub.Bit
import dev.tenshell.kit.Act
import dev.tenshell.kit.Field
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Held
import dev.tenshell.kit.Part
import dev.tenshell.kit.Stop
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import kotlin.math.max

/** One line with its name in it: in the row's middle while it is empty, small over what is written after that. */
class Named(context: Context, private val label: String, start: String = "", secret: Boolean = false, private val changed: (String) -> Unit = {}) : Part() {
    val field: Field = Field(context, "", 37f) { lift(); changed(it) }.apply {
        plain = true
        maxLines = 1; isSingleLine = true; if (start.isNotEmpty()) fill(start)
        inputType = InputType.TYPE_CLASS_TEXT or if (secret) InputType.TYPE_TEXT_VARIATION_PASSWORD else InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        if (secret) { typeface = Look.regular; transformationMethod = android.text.method.PasswordTransformationMethod.getInstance() }
    }
    val words get() = field.text.toString().trim()
    private val float: Glide = Glide(if (start.isEmpty()) 0f else 1f) { form.invalidate() }
    private fun lift() { val up = if (field.isFocused || field.text.isNotEmpty()) 1f else 0f; if (float.to != up) float.go(up, 150f) }
    override fun turned(f: Field, has: Boolean) = lift()
    /** What Enter does in it, besides going on to the next. */
    var done: (() -> Unit)? = null
    override fun enter(f: Field): Boolean { done?.invoke() ?: return false; return true }
    override val tall = 92f
    override val stops get() = listOf(Stop(1f, 720f, 0f, 89f, field, this, pad = 20f)).map { Stop(it.x0, it.x1, 34f, 84f, field, this, pad = 20f) }
    override fun draw(c: Canvas, y: Float) {
        val t = float.at; name.textSize = 37.5f - 13.5f * t; name.typeface = if (t > 0f) Look.lightItalic else Look.italic
        name.color = if (form.colors.bright) 0xFF555555.toInt() else 0xFFA0A0A0.toInt(); c.drawText(label, 16f, y + 58f - 32f * t, name)
        form.paint.color = if (form.colors.bright) 0xFFD6D6D6.toInt() else form.colors.bandRule; c.drawRect(0f, y + 89f, 720f, y + 92f, form.paint)
    }
    private companion object { val name = Look.text(37.5f, Look.italic, 0) }
}

/** What the letter says: it grows with it. [room]: how far down it reaches at the least. */
class Words(context: Context, start: String, private val room: () -> Float, private val changed: () -> Unit) : Part() {
    val field: Field = Field(context, "", 27.5f * Look.scale) { form.arrange(); changed() }.apply {
        plain = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        gravity = Gravity.TOP; setPadding(0, 40, 0, 0); isSingleLine = false; maxLines = Int.MAX_VALUE; setLineSpacing(0f, 1.02f); if (start.isNotEmpty()) { fill(start); setSelection(0) }
        addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> if (last != layout?.height) { last = layout?.height; post { form.arrange() } } }
        moved = { form.follow(this) }
    }
    private var last: Int? = null
    override val tall get() = max(room(), 40f + (field.layout?.height ?: 0) + 16f)
    override val stops get() = listOf(Stop(-7f, 720f, 0f, tall, field, this, pad = 4f))
    override fun draw(c: Canvas, y: Float) {}
}

/** One of several, under its name; pressed, they open below it, three at the most. */
class Choice(private val label: String, private val list: List<String>, start: Int, private val picked: (Int) -> Unit) : Part() {
    var at = start; private set
    private val drop: Glide = Glide { form.arrange() }
    private val open get() = drop.to > 0f
    private val room = minOf(list.size, 3) * ROW
    private val slide = Scroll().apply { end = max(0f, list.size * ROW - room) }
    override val tall get() = 99f + room * drop.at
    override val stops: List<Stop> get() = listOf(Stop(0f, 720f, 0f, 97f, key = this) { if (open) close() else { slide.to((at * ROW).coerceAtMost(slide.end)); drop.go(1f, 150f) { form.reveal(this) }; form.pagesFocus(this to at) } }) +
        if (open) list.indices.map { n -> Stop(0f, 720f, 99f + n * ROW - slide.at, 99f + ROW + n * ROW - slide.at, key = this to n) { at = n; picked(n); form.invalidate(); form.postDelayed({ close() }, 200) } } else emptyList()
    private fun close() { drop.go(0f, 150f) { form.stand(this) } }
    override fun step(now: Long) = slide.step(now)
    override fun grab(x: Float, y: Float) = open && slide.end > 0f && y > 99f
    override fun drag(by: Float) { slide.drag(by); form.invalidate() }
    override fun let(speed: Float) { slide.release(-speed, System.nanoTime()); form.invalidate() }
    override fun key(code: Int, stop: Stop): Boolean {
        if (!open) return false
        val n = (stop.key as? Pair<*, *>)?.second as? Int ?: return false
        val to = when (code) { KeyEvent.KEYCODE_DPAD_UP -> n - 1; KeyEvent.KEYCODE_DPAD_DOWN -> n + 1; else -> return true }
        if (to in list.indices) { if (to * ROW < slide.at) slide.glide(to * ROW) else if (to * ROW + ROW > slide.at + room) slide.glide(to * ROW + ROW - room); form.pagesFocus(this to to) } else if (to < 0) close()
        return true
    }
    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; val lit = form.lights(this); val bright = form.colors.bright
        if (lit) { p.color = Look.FOCUS; c.drawRect(0f, y, 720f, y + 97f, p) } else if (form.presses(this)) { p.color = form.press; c.drawRect(0f, y, 720f, y + 97f, p) }
        val ink = if (lit) Color.WHITE else form.colors.text
        name.color = if (lit) 0xD0FFFFFF.toInt() else if (bright) 0xFF555555.toInt() else 0xFFA0A0A0.toInt(); c.drawText(label, 16f, y + 30f, name)
        value.color = ink; val t = Look.short(list.getOrElse(at) { "" }, value, 620f); c.drawText(t, 0, t.length, 16f, y + 74f, value)
        c.save(); c.rotate(180f * drop.at, 687f, y + 48f); p.color = ink; p.strokeWidth = 3f; p.strokeCap = Paint.Cap.ROUND; c.drawLine(676f, y + 43f, 687f, y + 54f, p); c.drawLine(687f, y + 54f, 698f, y + 43f, p); p.strokeCap = Paint.Cap.BUTT; c.restore()
        p.color = form.colors.rule; c.drawRect(0f, y + 97f, 720f, y + 99f, p)
        if (drop.at == 0f) return
        c.save(); c.clipRect(0f, y + 99f, 720f, y + 99f + room * drop.at)
        for ((n, w) in list.withIndex()) {
            val top = y + 99f + n * ROW - slide.at; val on = form.lights(this to n)
            p.color = if (on) Look.FOCUS else if (bright) 0xFFF3F3F3.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(0f, top, 720f, top + ROW, p)
            if (form.presses(this to n)) { p.color = form.press; c.drawRect(0f, top, 720f, top + ROW, p) }
            p.color = form.colors.rule; c.drawRect(0f, top + ROW - 2f, 720f, top + ROW, p)
            value.color = if (on) Color.WHITE else form.colors.text; val s = Look.short(w, value, 600f); c.drawText(s, 0, s.length, 32f, top + 50f, value)
            if (n == at) Look.icon(c, "check-bold", 687f, top + 40f, 36f, if (on) Color.WHITE else Look.ACCENT)
        }
        c.restore()
    }
    private companion object { const val ROW = 80f; val name = Look.text(24f, Look.lightItalic, 0); val value = Look.text(31.7f, Look.regular, 0) }
}

/** BB10's switch, behind what it is for: a pill of 96 x 56 px, its knob with a ring on it while off and a bar while on. */
class Switch(private val words: String, start: Boolean, private val turned: (Boolean) -> Unit = {}) : Part() {
    var on = start; private set
    private val knob: Glide = Glide(if (start) 1f else 0f) { form.invalidate() }
    private val tint: Glide = Glide(if (start) 1f else 0f) { form.invalidate() }
    override val tall = 88f
    override val stops = listOf(Stop(0f, 720f, 0f, 86f, key = this) { on = !on; val to = if (on) 1f else 0f; knob.go(to, 215f); if (on) tint.go(to, 250f, ease = { 1 - (1 - it) * (1 - it) }) else tint.set(to); turned(on) })
    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; val lit = form.lights(this); val bright = form.colors.bright; val mid = y + 43f; val t = tint.at
        ink.color = form.colors.text; val s = Look.short(words, ink, 560f); c.drawText(s, 0, s.length, 16f, y + 54f, ink)
        // Under the trackpad the pill darkens and a halo lies round the knob.
        p.color = Look.mix(if (bright) (if (lit) 0xFF909090 else 0xFFCCCCCC).toInt() else (if (lit) 0xFF383838 else 0xFF4A4A4A).toInt(), if (lit) DEEP else Look.ACCENT, t)
        c.drawRoundRect(608f, mid - 28f, 704f, mid + 28f, 28f, 28f, p)
        val x = 636f + 40f * knob.at
        if (lit) { p.color = Look.fade(DEEP, .5f); c.drawCircle(x, mid, 41f, p) } else if (form.presses(this)) { p.color = if (bright) 0x26000000 else 0x26FFFFFF; c.drawCircle(x, mid, 41f, p) }
        p.color = Color.WHITE; c.drawCircle(x, mid, 22f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = Look.fade(0xFF989898.toInt(), 1f - t); c.drawCircle(x, mid, 7f, p); p.style = Paint.Style.FILL
        p.color = Look.fade(Look.FOCUS, t); c.drawRect(x - 1f, mid - 8f, x + 1f, mid + 8f, p)
        p.color = form.colors.rule; c.drawRect(0f, y + 86f, 720f, y + 88f, p)
    }
    private companion object { val ink = Look.text(31.7f, Look.regular, 0); const val DEEP = 0xFF087099.toInt() }
}

/** A file that goes with the letter. [step]: how much of it is here, null when all is. */
class With(val name: String, val type: String, var size: Long, private val look: (With) -> Unit, private val gone: (With) -> Unit) : Part() {
    var open: (() -> java.io.InputStream)? = null
    var step: Float? = null
    override val tall = 88f
    override val stops get() = listOf(Stop(0f, 648f, 0f, 86f, key = this, held = { Held(name, "", listOf(Act("Open", "arrow-square-out", "O") { look(this) }, Act("Remove", "trash", "Del", last = true) { gone(this) })) }) { look(this) }, Stop(650f, 720f, 0f, 86f, key = this to "gone") { gone(this) })
    override fun key(code: Int, stop: Stop): Boolean { if (code != KeyEvent.KEYCODE_DEL) return false; gone(this); return true }
    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; val lit = form.lights(this); if (lit) { p.color = Look.FOCUS; c.drawRect(0f, y, 648f, y + 86f, p) } else if (form.presses(this)) { p.color = form.press; c.drawRect(0f, y, 648f, y + 86f, p) }
        Look.icon(c, Bit(android.net.Uri.EMPTY, type, name).icon, 52f, y + 43f, 56f, if (lit) Color.WHITE else form.colors.text)
        ink.color = if (lit) Color.WHITE else form.colors.text; val s = TextUtils.ellipsize(name, ink, 530f, TextUtils.TruncateAt.MIDDLE); c.drawText(s, 0, s.length, 96f, y + 42f, ink)
        val t = step
        if (t != null) { p.color = form.colors.bandRule; c.drawRect(96f, y + 58f, 630f, y + 64f, p); p.color = Look.ACCENT; c.drawRect(96f, y + 58f, 96f + 534f * t, y + 64f, p) }
        else if (size > 0) { small.color = if (lit) 0xD0FFFFFF.toInt() else form.colors.second; c.drawText(android.text.format.Formatter.formatShortFileSize(form.context, size), 96f, y + 72f, small) }
        dev.tenshell.kit.Line.cross(c, form, this to "gone", y + 43f); p.color = form.colors.rule; c.drawRect(0f, y + 86f, 720f, y + 88f, p)
    }
    private companion object { val ink = Look.text(31.7f, Look.regular, 0); val small = Look.text(23.7f, Look.regular, 0) }
}

/** The letter that is answered, under what one writes; it can be left out. */
class Quoted(html: String, private val gone: () -> Unit) : Part() {
    private val layout: StaticLayout by lazy {
        val s = Html.fromHtml(html.take(60_000), Html.FROM_HTML_MODE_COMPACT).toString().replace('\uFFFC', ' ').trim().take(12_000)
        StaticLayout.Builder.obtain(s, 0, s.length, ink, 702).setLineSpacing(0f, 1.02f).build()
    }
    override val tall get() = 24f + layout.height + 24f
    override val stops = listOf(Stop(0f, 720f, 0f, 60f, key = this, held = { Held("Original Message", "", listOf(Act("Remove Original Message", "trash", "Del", last = true) { gone() })) }))
    override fun key(code: Int, stop: Stop): Boolean { if (code != KeyEvent.KEYCODE_DEL) return false; gone(); return true }
    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; p.color = if (form.lights(this)) Look.FOCUS else if (form.colors.bright) 0xFFB5C4DF.toInt() else 0xFF3C4A50.toInt(); c.drawRect(9f, y + 8f, 711f, y + if (form.lights(this)) 12f else 10f, p)
        ink.color = form.colors.text; c.save(); c.translate(9f, y + 24f); layout.draw(c); c.restore()
    }
    private companion object { val ink get() = own; private val own = Look.text(27.5f, Look.regular, 0) }
}

/** A line of soft words. */
class Note(private val words: String, private val red: Boolean = false) : Part() {
    private val layout: StaticLayout by lazy { StaticLayout.Builder.obtain(words, 0, words.length, ink, 688).build() }
    override val tall get() = layout.height + 26f
    override fun draw(c: Canvas, y: Float) { ink.color = if (red) 0xFFEC5050.toInt() else form.colors.text; c.save(); c.translate(16f, y + 13f); layout.draw(c); c.restore() }
    private companion object { val ink = Look.text(27.7f, Look.regular, 0) }
}
