package dev.tenshell.hub

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.text.InputType
import android.text.StaticLayout
import android.text.format.DateFormat
import android.text.util.Linkify
import android.telephony.SmsMessage
import android.view.KeyEvent
import android.view.View
import dev.tenshell.kit.Act
import dev.tenshell.kit.Field
import dev.tenshell.kit.Foot
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.kit.Desk
import dev.tenshell.system.Go
import dev.tenshell.ui.Look
import java.util.Date
import kotlin.math.max
import kotlin.math.min

/** BB10's conversation: ours at the left, theirs at the right by their picture, the field over the bar. */
class TalkPage(context: Context, var talk: Talk, private val start: String = "") : ListPage(context) {
    override val name get() = talk.name
    override val searches get() = false
    override val top get() = HEAD
    override val empty get() = ""
    private var lines = listOf<Line>()
    private var hints = listOf<String>()
    private var picture: Uri? = null; private var shot: Bitmap? = null
    private var why: String? = null
    private val say: Field = Field(context, "Enter a message") { talk.draft = it; count(); if (it.isEmpty() != wasEmpty) { wasEmpty = it.isEmpty(); buttons() } }.apply {
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        maxLines = 5; enter = { send(); true }
    }
    private var wasEmpty = true
    private var left = ""
    private val watch: () -> Unit = { load() }
    private var first = true

    private val who = Look.words(36f, Look.regular, 0, Paint.Align.CENTER)
    private val under = Look.text(19f, Look.semibold, 0, Paint.Align.CENTER)
    private val chip = Look.words(28f, Look.regular, 0)
    private val small = Look.text(19f, Look.regular, 0, Paint.Align.RIGHT)

    /** From the foot up: the field, what goes with it, the chips. */
    private val tall get() = say.height.coerceAtLeast(38) + 34
    private val extra get() = (if (picture != null) 104 else 0) + (if (why != null) 34 else 0)
    override val foots get() = (if (canSay) FOOT - tall - extra - (if (hints.isEmpty()) 0 else 72) else FOOT) - lift
    private val canSay: Boolean get() = say.visibility == View.VISIBLE

    init {
        put(say, 18, 0, 684, LayoutParams.WRAP_CONTENT)
        say.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob -> if (b - t != ob - ot) { place(); post { show(rows); stay() } } }
    }

    override fun came() {
        Notices.changed += watch
        buttons(); say.fill(start.ifEmpty { talk.draft }); wasEmpty = say.text.isEmpty(); count(); place(); load()
        if (canSay) say.requestFocus()
    }
    override fun left() { super.left(); Notices.changed -= watch; talk.draft = say.text.toString() }

    override fun seen() = load()
    private fun load() = Desk.work.execute {
        val l = talk.lines(); val h = talk.hints; val able = talk.canSend; if (onTop && (context as? Attaches)?.seen == true) talk.read()
        post {
            val new = l.size > lines.size; lines = l; hints = h; chips = emptyList()
            say.visibility = if (able) View.VISIBLE else View.GONE; buttons()
            val low = first || new || scroll.at >= scroll.end - 4
            show(rows(l)); if (low) scroll.to(scroll.end); first = false; invalidate()
        }
    }

    private fun stay() { scroll.to(scroll.end); invalidate() }
    private fun place() { say.translationY = FOOT - lift - say.height.coerceAtLeast(38) - 17f; invalidate() }
    override fun lift(px: Int) { val low = scroll.at >= scroll.end - 4; super.lift(px); place(); if (low) stay() }

    private fun buttons() = foot.set {
        start = Foot.Start.BACK; onStart = { pages.back() }; onDots = { pages.menu() }; dots = true
        this.left = if (talk.canAttach) Act("Attach", "paperclip") { (context as? Attaches)?.pick { u -> attach(u) } } else null
        right = if (canSay) Act("Send", "paper-plane-right", on = say.text.isNotBlank() || picture != null) { send() } else Act("Open", "arrow-square-out") { talk.title() }
    }

    fun attach(u: Uri?) { picture = u; shot = u?.let { thumb(it) }; buttons(); place(); show(rows); stay() }
    private fun thumb(u: Uri): Bitmap? = try { context.contentResolver.loadThumbnail(u, android.util.Size(240, 240), null) } catch (e: Exception) { try { context.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 }) } } catch (e: Exception) { null } }

    /** What is left of a text, once it counts. */
    private fun count() {
        val t = say.text.toString()
        val c = if (talk.app != null || t.isEmpty()) null else SmsMessage.calculateLength(t, false)
        left = if (c == null || (c[0] < 2 && c[2] > 20)) "" else if (c[0] > 1) "${c[2]} (${c[0]})" else "${c[2]}"
        invalidate()
    }

    private fun send(words: String = say.text.toString().trim()) {
        if (words.isEmpty() && picture == null) return
        val p = picture
        say.fill(""); wasEmpty = true; talk.draft = ""; picture = null; shot = null; why = null; hints = emptyList(); count(); buttons(); place()
        Desk.work.execute {
            val no = talk.send(words, p)
            post { why = no; if (no != null && say.text.isEmpty()) { say.fill(words); wasEmpty = false; buttons() }; Notices.changed.toList().forEach { it() }; load() }
        }
    }

    // ---- what was said

    private fun rows(l: List<Line>): List<Row> {
        val out = ArrayList<Row>(); var day = ""; val format = DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMM")
        for ((n, m) in l.withIndex()) {
            val d = DateFormat.format(format, Date(m.time)).toString()
            if (d != day) { out += Day(d); day = d }
            val before = l.getOrNull(n - 1)
            out += Said(m, m.mine || before == null || before.mine || before.who != m.who || out.last() is Day)
        }
        return out
    }

    private class Day(val words: String) : Row("day $words", 58f) {
        override val lights get() = false; override val stays get() = false; override val own get() = true
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) { val p = middle; p.color = if (l.colors.surface == -1) 0xFF646464.toInt() else 0xFF9E9E9E.toInt(); c.drawText(words, W / 2, y + 38f, p) }
        companion object { val middle = Look.words(24f, Look.regular, 0, Paint.Align.CENTER) }
    }

    private inner class Said(val m: Line, val face: Boolean) : Row("line ${m.id}", tallOf(m)) {
        override val own get() = true
        override val name get() = m.text.ifEmpty { "Picture" }
        override fun open() { if (m.state == State.FAILED) ask(m) else if (m.picture != null) pages.push(PicturePage(context, m.picture)) else follow(m.text) }
        override fun acts() = listOfNotNull(
            if (m.text.isNotEmpty()) Act("Copy", "copy", "C") { Notices.copy(context, m.text); pages.toast.say("Copied") } else null,
            Notices.codeIn(m.text)?.let { code -> Act("Copy $code", "copy") { Notices.copy(context, code); pages.toast.say("Copied") } },
            if (m.state == State.FAILED) Act("Send Again", "arrow-counter-clockwise") { again(m) } else null,
            if (m.picture != null) Act("Share", "share-network") { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, m.picture).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null), Go.plain()) } else null,
            Act("Delete", "trash", "Del", last = true) { fold(key) { Desk.work.execute { talk.drop(m); post { load() } } } },
        )

        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val bright = l.colors.surface == -1; val b = body(m); val pic = pictures[m.id]
            val w = widthOf(m, b); val h = tall - 10f; val x = if (m.mine) 18f else W - 9f - 72f - 6f - w; val t = y + 5f
            if (!m.mine && face) {
                val fx = W - 81f; val f = m.face ?: talk.face
                if (f != null) Type.face(c, f, fx, t, 72f)
                else { l.paint.color = if (bright) 0xFFB4C8CD.toInt() else 0xFF2A2A2A.toInt(); c.drawRect(fx, t, fx + 72f, t + 72f, l.paint); Look.icon(c, "user-fill", fx + 36f, t + 38f, 56f, if (bright) Color.WHITE else 0xFF6E6E6E.toInt()) }
            }
            l.paint.color = if (lit) Look.FOCUS else if (bright) Color.WHITE else 0xFF323232.toInt(); c.drawRect(x, t, x + w, t + h, l.paint)
            l.paint.color = if (m.mine) 0xFF969696.toInt() else 0xFF0092CC.toInt(); c.drawRect(x, t + h - 3f, x + w, t + h, l.paint)
            val soft = if (lit) 0xD0FFFFFF.toInt() else if (bright) 0xFF646464.toInt() else 0xFFBDBDBD.toInt()
            val inset = if (m.mine) 42f else 18f
            if (m.mine) Look.icon(c, when (m.state) { State.FAILED -> "warning-circle"; State.SENDING -> "clock"; State.DELIVERED -> "checks"; else -> "check" }, x + 22f, t + 31f, 28f, if (m.state == State.FAILED && !lit) 0xFFE8302F.toInt() else soft)
            var ty = t + 13f
            if (m.picture != null) { if (pic != null) Type.face(c, pic, x + inset, ty, 360f, 270f) else fetch(m); ty += 278f }
            if (m.file != null) { Look.icon(c, "file", x + inset + 18f, ty + 22f, 40f, soft); Type.time.textAlign = Paint.Align.LEFT; Type.time.color = soft; c.drawText(m.file, x + inset + 46f, ty + 30f, Type.time); Type.time.textAlign = Paint.Align.RIGHT; ty += 48f }
            b.paint.color = if (lit) Color.WHITE else if (bright) 0xFF121212.toInt() else Color.WHITE
            c.save(); c.translate(x + inset, ty); b.draw(c); c.restore()
            val at = DateFormat.getTimeFormat(context).format(Date(m.time)); stamp.color = soft
            var sx = x + inset
            if (talk.group && !m.mine && m.who.isNotEmpty()) { whoIn.color = if (lit) Color.WHITE else 0xFF0092CC.toInt(); val s = Look.short(m.who, whoIn, w - 120f); c.drawText(s, 0, s.length, sx, t + h - 14f, whoIn); sx += whoIn.measureText(s, 0, s.length) + 12f }
            c.drawText(at, sx, t + h - 14f, stamp)
        }
    }

    private val stamp = Look.words(19f, Look.regular, 0)
    private val whoIn = Look.words(19f, Look.semibold, 0)
    private val bodies = HashMap<String, StaticLayout>()
    private fun room(m: Line) = if (m.mine) W - 18f - 112f - 42f - 14f else W - 72f - 9f - 72f - 6f - 18f - 14f
    private fun body(m: Line): StaticLayout = bodies.getOrPut(m.text) { m.text.let { t ->
        val s = android.text.SpannableString(t); Linkify.addLinks(s, Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES or Linkify.PHONE_NUMBERS)
        StaticLayout.Builder.obtain(s, 0, s.length, Look.words(28f, Look.regular, 0).apply { linkColor = 0xFF0092CC.toInt() }, room(m).toInt()).build()
    } }
    private fun widthOf(m: Line, b: StaticLayout): Float {
        var w = 0f; if (m.text.isNotEmpty()) for (n in 0 until b.lineCount) w = max(w, b.getLineWidth(n))
        if (m.picture != null) w = max(w, 360f)
        if (m.file != null) w = max(w, 46f + Type.time.measureText(m.file))
        w = max(w, stamp.measureText("00:00 MM") + if (talk.group && !m.mine) whoIn.measureText(m.who) + 12f else 0f)
        return min(w, room(m)) + (if (m.mine) 42f else 18f) + 14f
    }
    private fun tallOf(m: Line) = max(if (m.mine) 0f else 72f, 13f + (if (m.picture != null) 278f else 0f) + (if (m.file != null) 48f else 0f) + (if (m.text.isEmpty()) 0f else body(m).height + 4f) + 24f * Type.k + 12f) + 10f

    private val pictures = HashMap<Long, Bitmap>(); private val asked = HashSet<Long>()
    private fun fetch(m: Line) { if (asked.add(m.id)) Desk.work.execute { thumb(m.picture!!)?.let { b -> post { pictures[m.id] = b; invalidate() } } } }

    /** The first address, number or page named in it. */
    private fun follow(t: String) {
        val s = android.text.SpannableString(t)
        if (!Linkify.addLinks(s, Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES or Linkify.PHONE_NUMBERS)) return
        val u = s.getSpans(0, s.length, android.text.style.URLSpan::class.java).minByOrNull { s.getSpanStart(it) }?.url ?: return
        try { context.startActivity(Intent(if (u.startsWith("tel:")) Intent.ACTION_DIAL else Intent.ACTION_VIEW, Uri.parse(u)), Go.plain()) } catch (e: Exception) {}
    }
    private fun ask(m: Line) = pages.dialog.ask("Not Sent", "Send this message again?", Act("Cancel") {}, Act("Send") { again(m) })
    private fun again(m: Line) = Desk.work.execute { talk.again(m); post { load() } }

    // ---- drawing round it

    override fun bar(c: Canvas) {
        // The ground of the conversation is its own.
        head(c, HEAD)
        if (at == On.HEAD) { fill.color = Look.FOCUS; c.drawRect(0f, BAR, W, HEAD - 4f, fill) }
        val ink = if (at == On.HEAD) Color.WHITE else colors.text
        who.color = ink; val t = Look.short(talk.name, who, 540f)
        c.drawText(t, 0, t.length, W / 2, if (talk.sub.isEmpty()) 95f else 84f, who)
        if (talk.sub.isNotEmpty()) { under.color = if (at == On.HEAD) 0xD0FFFFFF.toInt() else colors.second; c.drawText(talk.sub, W / 2, 111f, under) }
        val f = talk.face
        if (f != null) Type.face(c, f, W - 78f, 46f, 72f)
        else { fill.color = if (colors.surface == -1) 0xFFD2D2D2.toInt() else 0xFF3C3C3C.toInt(); c.drawRect(W - 78f, 46f, W - 6f, 118f, fill); Look.icon(c, if (talk.group) "users-fill" else "user-fill", W - 42f, 84f, 56f, if (colors.surface == -1) Color.WHITE else 0xFF787878.toInt()) }
        if (canSay) composer(c)
    }

    override fun ground(c: Canvas) { fill.color = if (colors.surface == -1) 0xFFCAE0E5.toInt() else Color.BLACK; c.drawRect(0f, HEAD, W, H, fill) }

    private var chips = listOf<Pair<Float, Float>>()
    private var chipAt = -1
    private fun composer(c: Canvas) {
        val low = FOOT - lift; var y = low - tall
        val bright = colors.surface == -1
        val topY = y - extra
        fill.color = if (bright) 0xFFF5F5F5.toInt() else 0xFF111111.toInt(); c.drawRect(0f, topY, W, low, fill)
        fill.color = if (bright) 0xFFCCCCCC.toInt() else 0xFF323232.toInt(); c.drawRect(0f, topY, W, topY + 2f, fill)
        why?.let { small.textAlign = Paint.Align.LEFT; small.color = 0xFFE8302F.toInt(); c.drawText(it, 18f, topY + 28f, small); small.textAlign = Paint.Align.RIGHT }
        if (picture != null) {
            y -= 96f; shot?.let { Type.face(c, it, 18f, y, 88f) } ?: Look.icon(c, "image", 62f, y + 44f, 72f, colors.second)
            Look.icon(c, "x", 676f, y + 44f, 44f, colors.second)
        }
        if (left.isNotEmpty()) { small.color = colors.second; c.drawText(left, 704f, low - tall + 16f, small) }
        if (hints.isEmpty()) return
        // What one might answer.
        val cy = topY - 64f; var x = 18f; val at = ArrayList<Pair<Float, Float>>()
        for ((n, h) in hints.withIndex()) {
            val t = Look.short(h, chip, 300f); val w = chip.measureText(t, 0, t.length) + 44f
            if (x + w > W - 12f) break
            fill.color = if (n == chipAt) Look.FOCUS else if (bright) 0xFFEFEFEF.toInt() else 0xFF323232.toInt(); c.drawRoundRect(x, cy, x + w, cy + 56f, 3f, 3f, fill)
            chip.color = if (n == chipAt) Color.WHITE else colors.text; c.drawText(t, 0, t.length, x + 22f, cy + 38f, chip)
            at += x to x + w; x += w + 10f
        }
        chips = at
    }

    override fun tap(x: Float, y: Float) {
        val low = FOOT - lift
        when {
            y in BAR..HEAD -> talk.title()
            canSay && hints.isNotEmpty() && y in low - tall - extra - 72f..low - tall - extra -> chips.indexOfFirst { x >= it.first && x <= it.second }.let { if (it >= 0) send(hints[it]) }
            canSay && picture != null && y > low - tall - 100f && y < low - tall && x > 620f -> attach(null)
            canSay && y > low - tall && y < low -> say.requestFocus()
            else -> super.tap(x, y)
        }
    }
    override fun lets(x: Float, y: Float) = !(canSay && y > FOOT - lift - tall && y < FOOT - lift)

    // ---- keys: what is typed goes into the field

    override fun toFoot() { chipAt = -1; if (hints.isNotEmpty() && canSay && at != On.NONE) { at = On.NONE; chipAt = 0; pages.requestFocus() } else if (canSay) { at = On.NONE; say.requestFocus() } else super.toFoot(); invalidate() }
    override fun toHead() { at = On.HEAD; invalidate() }

    override fun key(code: Int, e: KeyEvent): Boolean {
        if (chipAt >= 0) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> chipAt = max(0, chipAt - 1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> chipAt = min(chips.size - 1, chipAt + 1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { val n = chipAt; chipAt = -1; say.requestFocus(); send(hints[n]) }
                KeyEvent.KEYCODE_DPAD_DOWN -> { chipAt = -1; say.requestFocus() }
                KeyEvent.KEYCODE_DPAD_UP -> { chipAt = -1; light(rows.last { it.lights }.key) }
                else -> { chipAt = -1; say.requestFocus(); return say.dispatchKeyEvent(e) }
            }
            invalidate(); return true
        }
        if (say.isFocused) when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> { pages.requestFocus(); if (hints.isNotEmpty()) { chipAt = 0; invalidate() } else rows.lastOrNull { it.lights }?.let { light(it.key) } ?: toHead(); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { pages.requestFocus(); foot.enter(); at = On.FOOT; return true }
            KeyEvent.KEYCODE_DPAD_CENTER -> return true
        }
        if (at == On.FOOT && code == KeyEvent.KEYCODE_DPAD_UP && canSay) { foot.light(-1); at = On.NONE; say.requestFocus(); return true }
        if (at == On.HEAD && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) { if (e.repeatCount == 0) talk.title(); return true }
        if (canSay && !say.isFocused && e.unicodeChar >= 32) { at = On.NONE; foot.light(-1); say.requestFocus(); return say.dispatchKeyEvent(e) }
        return super.key(code, e)
    }

    override fun acts(): List<Act> = talk.acts() + Act("Delete Conversation", "trash", last = true) { val p = pages.beneath; pages.pop(); p?.postDelayed({ p.erase(talk.key) }, 280) }
    override fun restyle() { super.restyle(); say.restyle() }

    companion object { const val HEAD = 128f }
}

/** The activity a page stands in: whether it is looked at, and pictures from it. */
interface Attaches { val seen: Boolean; fun pick(got: (Uri) -> Unit) }
