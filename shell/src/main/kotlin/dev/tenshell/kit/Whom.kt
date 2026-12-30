package dev.tenshell.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.KeyEvent
import dev.tenshell.ui.Look

/** Someone to write to: a number or an address, and whose it is. */
class Mate(val at: String, val name: String, val kind: String = "", val face: Bitmap? = null, val good: Boolean = true)

/**
 * BB10's row of whom to write to. Its name stands small over what is in it; each one is a plate, three to a line;
 * what is typed is looked up below, over the whole page. A plate pressed shows its address, and a cross.
 */
class Whom(
    context: Context, private val label: String, private val deep: Float, private val find: (String, (List<Mate>) -> Unit) -> Unit, private val make: (String) -> Mate,
    private val held: (Mate) -> List<Act>, private val plus: () -> Unit, private val changed: () -> Unit,
) : Part() {
    val list = ArrayList<Mate>()
    val type: Field = Field(context, "", 35.5f) { typed(it) }.apply { inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS; bare = { if (list.isNotEmpty()) away(list.last()) } }
    private var open: Mate? = null
    private var found = listOf<Mate>()
    private var turn = 0
    private val typing get() = type.isFocused && type.text.isNotBlank()
    private val float: Glide = Glide { if (placed) form.invalidate() }
    val words get() = type.text.toString().trim()

    fun add(m: Mate) { if (list.none { it.at == m.at }) list += m; type.fill(""); found = emptyList(); open = null; over(); form.stand(type); changed() }
    fun put(l: List<Mate>) { list.clear(); list += l; float.set(if (l.isEmpty()) 0f else 1f) }
    private fun away(m: Mate) { list.remove(m); open = null; form.arrange(); form.stand(type); changed() }
    /** What is still being typed counts too. */
    fun settle() { if (words.isNotEmpty()) { val m = make(words); if (list.none { it.at == m.at }) list += m; type.fill(""); found = emptyList(); over(); changed() } }

    private fun over() { form.solo = if (typing) this else null; form.arrange(); lift() }
    private fun lift() { val up = if (type.isFocused || list.isNotEmpty() || type.text.isNotEmpty()) 1f else 0f; if (float.to != up) float.go(up, 150f) }
    private fun typed(t: String) {
        if (t.endsWith(",") || t.endsWith(";")) { val w = t.dropLast(1).trim(); type.fill(""); if (w.isNotEmpty()) add(make(w)); return }
        open = null; val n = ++turn; over(); changed()
        if (t.isBlank()) found = emptyList() else find(t.trim()) { l -> if (n == turn) { found = l; form.arrange() } }
    }
    override fun enter(f: Field): Boolean {
        if (!typing) return false
        val w = words; val m = found.firstOrNull() ?: make(w); add(m)
        // Faster than the names were found: it becomes who was meant as soon as they are.
        if (!m.good) find(w) { l -> val n = list.indexOf(m); val who = l.firstOrNull(); if (n >= 0 && who != null) { if (list.any { it.at == who.at }) list.removeAt(n) else list[n] = who; form.arrange(); changed() } }
        return true
    }
    override fun turned(f: Field, has: Boolean) { if (has) open = null else if (!f.text.isBlank() && !form.lights(this to 0) && found.indices.none { form.lights(this to it) }) f.post { if (!f.isFocused && found.indices.none { form.lights(this to it) }) settle() }; f.post { over() } }

    // Where the next one goes.
    private val cell get() = if (typing) 0 else list.size
    private val lines get() = if (typing) 1 else maxOf(1, (if (type.isFocused) list.size else list.size - 1) / 3 + 1)
    private val base get() = if (typing) 91f else deep + 60f * (lines - 1)
    override val tall get() = base + if (typing) found.size * ROW else if (open != null) ROW else 0f

    override val stops: List<Stop> get() {
        val out = ArrayList<Stop>()
        if (!typing) for ((n, m) in list.withIndex()) {
            val x = 16f + 234f * (n % 3); val y = 38f + 60f * (n / 3)
            if (m === open) out += Stop(x + 170f, x + 218f, y, y + 48f, key = this to "gone") { away(m) }
            out += Stop(x, if (m === open) x + 170f else x + 218f, y, y + 48f, key = m, held = { Held(m.name, m.at, listOf(Act("Copy", "copy") { copy(m) }) + held(m) + Act("Remove", "trash", "Del", last = true) { away(m) }) }) { open = if (open === m) null else m; form.pagesFocus(m); form.arrange() }
        }
        val row = cell / 3; val shut = !type.isFocused && list.isNotEmpty() && row >= lines
        val top = if (typing) 44f else if (row == 0) 42f else 38f + 60f * row
        val x = 1f + 234f * (if (shut) 0 else cell % 3)
        out += Stop(x, 655f, if (shut) base - 8f else top, if (shut) base - 6f else top + 48f, type, type, pad = 15f)
        if (adds) out += Stop(655f, 719f, plusAt - 30f, plusAt + 30f, key = this to "plus") { settle(); plus() }
        if (typing) for ((n, m) in found.withIndex()) out += Stop(0f, 720f, 91f + n * ROW, 91f + (n + 1) * ROW, key = this to n) { add(m) }
        else { open?.let { m -> out += Stop(0f, 720f, base, base + ROW, key = this to "card") { held(m).firstOrNull()?.run?.invoke() } }; out += Stop(0f, 655f, 0f, base, key = this to "row", finger = true) { form.stand(type) } }
        return out.filter { it.x1 > it.x0 }
    }
    /** A full line that is not written in has no room for it, as on a BlackBerry. */
    private val adds get() = !typing && (type.isFocused || list.isEmpty() || list.size % 3 != 0)
    private val plusAt get() = if (lines == 1) deep / 2 else base - 32f
    private fun copy(m: Mate) { form.context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText(null, m.at)) }

    override fun key(code: Int, stop: Stop): Boolean {
        if (code == KeyEvent.KEYCODE_DEL) { (stop.key as? Mate)?.let { away(it); return true }; return false }
        return false
    }

    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; val bright = form.colors.bright; val wash = if (bright) 0xFFE4ECEF.toInt() else 0xFF18262C.toInt()
        // Its name: in the row's middle while it is empty, small over it after that.
        val t = float.at; val s = 37.5f - 13.5f * t
        name.textSize = s; name.color = if (bright) 0xFF555555.toInt() else 0xFFA0A0A0.toInt(); c.drawText(label, 16f, y + 54f - 26f * t, name)
        if (typing) {
            for ((n, m) in found.withIndex()) {
                val top = y + 91f + n * ROW; val lit = form.lights(this to n)
                p.color = if (lit) Look.FOCUS else if (n == 0) wash else if (bright) 0xFFF2F2F2.toInt() else 0xFF1C1C1C.toInt(); c.drawRect(0f, top, 720f, top + 89f, p)
                if (form.presses(this to n)) { p.color = form.press; c.drawRect(0f, top, 720f, top + 89f, p) }
                p.color = if (bright) 0xFFCED5D8.toInt() else 0xFF323232.toInt(); c.drawRect(0f, top + 89f, 720f, top + ROW, p)
                var x = 16f; if (m.face != null) { Type.face(c, m.face, 8f, top + 9f, 72f); x = 96f }
                who.color = if (lit) Color.WHITE else form.colors.text; val one = m.name == m.at || m.at.isEmpty()
                val w = Look.short(m.name, who, 700f - x); c.drawText(w, 0, w.length, x, top + if (one) 57f else 41f, who)
                if (!one) { at.color = if (lit) 0xD0FFFFFF.toInt() else form.colors.second; val a = Look.short(if (m.kind.isEmpty()) m.at else "${m.kind}  ${m.at}", at, 700f - x); c.drawText(a, 0, a.length, x, top + 74f, at) }
            }
            return
        }
        for ((n, m) in list.withIndex()) {
            val x = 16f + 234f * (n % 3); val top = y + 38f + 60f * (n / 3); val lit = form.lights(m); val on = m === open
            val (a, b) = if (lit || on) 0xFF087099.toInt() to 0xFF065F82.toInt() else if (bright) 0xFFEFEFEF.toInt() to 0xFFE6E6E6.toInt() else 0xFF323232.toInt() to 0xFF282828.toInt()
            ramp(top, if (bright) 0xFFEFEFEF.toInt() else 0xFF323232.toInt(), if (bright) 0xFFE6E6E6.toInt() else 0xFF282828.toInt()); c.drawRoundRect(x, top, x + 218f, top + 48f, 4f, 4f, plate)
            val end = if (on) x + 170f else x + 218f
            if (lit || on) { c.save(); c.clipRect(x, top, end, top + 48f); ramp(top, a, b); c.drawRoundRect(x, top, x + 218f, top + 48f, 4f, 4f, plate); c.restore() }
            if (form.presses(m)) { p.color = form.press; c.drawRoundRect(x, top, end, top + 48f, 4f, 4f, p) }
            chip.color = if (lit || on) Color.WHITE else if (!m.good) RED else form.colors.text
            val w = Look.short(m.name, chip, 198f)
            c.save(); c.clipRect(x + 6f, top, end - 4f, top + 48f); c.drawText(w, 0, w.length, x + 109f, top + 36f, chip); c.restore()
            if (on) { val k = this to "gone"; if (form.lights(k)) { p.color = Look.FOCUS; c.drawRect(end, top, x + 218f, top + 48f, p) }; Look.icon(c, "x-bold", x + 194f, top + 24f, 26f, if (form.lights(k)) Color.WHITE else form.colors.text) }
        }
        val k = this to "plus"
        if (adds) {
        if (form.lights(k) || form.presses(k)) { p.color = if (form.lights(k)) Look.FOCUS else form.press; c.drawRect(655f, y + plusAt - 30f, 719f, y + plusAt + 30f, p) }
        p.color = if (form.lights(k)) Color.WHITE else if (bright) 0xFF333333.toInt() else form.colors.text; c.drawRect(674f, y + plusAt - 1.5f, 701f, y + plusAt + 1.5f, p); c.drawRect(686f, y + plusAt - 13.5f, 689f, y + plusAt + 13.5f, p)
        }
        val m = open
        if (m == null) { p.color = form.colors.bandRule; c.drawRect(0f, y + base - 2f, 720f, y + base, p); return }
        // The one pressed: where it writes to.
        val top = y + base; val lit = form.lights(this to "card")
        p.color = if (lit) Look.FOCUS else wash; c.drawRect(0f, top, 720f, top + 89f, p); p.color = if (bright) 0xFFA5AAAD.toInt() else 0xFF3C4A50.toInt(); c.drawRect(0f, top + 89f, 720f, top + ROW, p)
        val soft = if (lit) Color.WHITE else if (bright) 0xFF4C4C4C.toInt() else 0xFFBDBDBD.toInt()
        at.color = soft; c.drawText(m.at, 16f, top + 75f, at)
        if (m.kind.isNotEmpty()) { at.textAlign = Paint.Align.RIGHT; c.drawText(m.kind, 640f, top + 40f, at); at.textAlign = Paint.Align.LEFT }
        held(m).firstOrNull()?.let { Look.icon(c, it.icon, 683f, top + 44f, 48f, if (lit) Color.WHITE else form.colors.text) }
    }
    private fun ramp(y: Float, a: Int, b: Int) { plate.shader = LinearGradient(0f, y, 0f, y + 48f, a, b, Shader.TileMode.CLAMP) }

    private companion object {
        const val ROW = 91f; const val RED = 0xFFCC0000.toInt()
        val plate = Paint(Paint.ANTI_ALIAS_FLAG); val name = Look.text(37.5f, Look.lightItalic, 0); val chip = Look.text(31.7f, Look.regular, 0, Paint.Align.CENTER)
        val who = Look.text(35.5f, Look.regular, 0); val at = Look.text(27.7f, Look.regular, 0)
    }
}

/** A square to tick, and what that means. */
class Tick(private val words: String, start: Boolean, private val turned: (Boolean) -> Unit) : Part() {
    var on = start; private set
    override val tall = 88f
    override val stops = listOf(Stop(0f, 720f, 0f, 86f, key = this) { on = !on; turned(on); form.invalidate() })
    override fun draw(c: Canvas, y: Float) {
        val p = form.paint; val lit = form.lights(this); val bright = form.colors.bright
        if (lit) { p.color = Look.FOCUS; c.drawRect(0f, y, 720f, y + 86f, p) }
        p.color = if (bright) 0xFFCCCCCC.toInt() else 0xFF505050.toInt(); c.drawRoundRect(17f, y + 21f, 61f, y + 65f, 4f, 4f, p)
        p.color = if (on) Look.ACCENT else if (bright) Color.WHITE else 0xFF1E1E1E.toInt(); c.drawRoundRect(19f, y + 23f, 59f, y + 63f, 3f, 3f, p)
        if (on) Look.icon(c, "check-bold", 39f, y + 43f, 32f, Color.WHITE)
        ink.color = if (lit) Color.WHITE else form.colors.text; c.drawText(words, 80f, y + 54f, ink)
        p.color = form.colors.rule; c.drawRect(0f, y + 86f, 720f, y + 88f, p)
    }
    private companion object { val ink = Look.text(31.7f, Look.regular, 0) }
}
