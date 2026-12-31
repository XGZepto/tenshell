package dev.tenshell.hub

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.text.StaticLayout
import android.text.format.DateFormat
import android.text.util.Linkify
import android.view.KeyEvent
import android.view.View
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Item
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.people.Cards
import dev.tenshell.system.Go
import dev.tenshell.ui.Look
import java.util.Date
import kotlin.math.max
import kotlin.math.min

/** BlackBerry 10's conversation page: our messages on the left, theirs on the right, grouped into cards. */
class TalkPage(context: Context, var talk: Talk, private val start: String = "", private val with: List<Uri> = emptyList()) : ListPage(context), Composer.Out {
    override val name get() = talk.name
    override val searches get() = false
    override val top get() = HEAD
    override val empty get() = ""
    private var lines = listOf<Line>()
    private var hints = listOf<String>()
    private val say = Composer(context, "Enter a message", talk.app == null, this)
    private val watch: () -> Unit = { load() }
    private var first = true; private var begun = false
    /** Messages being downloaded again that have not arrived yet. */
    private val coming = HashSet<Long>()

    private val who = Look.text(35.6f, Look.regular, 0, Paint.Align.CENTER)
    private val under = Look.text(23.7f, Look.regular, 0, Paint.Align.CENTER)
    private val chip = Look.words(28f, Look.regular, 0)

    private val canSay: Boolean get() = say.visibility == View.VISIBLE
    private val low get() = FOOT - lift - if (canSay) say.height else 0
    /** The bottom of the list, above the compose panel and suggested replies. */
    override val foots get() = low - if (hints.isEmpty() || !canSay) 0 else 72

    init { put(say, 0, 0, W.toInt(), LayoutParams.WRAP_CONTENT) }

    override fun came() {
        Notices.changed -= watch; Notices.changed += watch
        if (!begun) { begun = true; val d = talk.draft; if (start.isNotEmpty() || with.isNotEmpty()) { say.put(start, with); keep() } else if (d != null) say.put(d.text, d.files) }
        buttons(); place(); load()
        if (canSay) say.enter()
    }
    override fun left() { super.left(); Notices.changed -= watch; keep() }
    private fun keep() { talk.draft = if (say.empty) null else Draft(say.text, say.files, talk.people) }

    override fun seen() = load()
    private fun load() = Desk.work.execute {
        val l = talk.lines(); val h = talk.hints; val able = talk.canSend; if (onTop && (context as? Attaches)?.seen == true) talk.read()
        val gone = dev.tenshell.texts.Mms.missedNow().map { -it }
        post {
            val again = coming.any { it in gone }; if (again) { coming -= gone.toSet(); pages.toast.say("Not downloaded") }
            val new = l.size > lines.size; val before = lines; lines = l; hints = h; chips = emptyList()
            coming.retainAll(l.filter { it.waits }.map { it.id }.toSet())
            // New messages stay marked until the page is left.
            fresh += l.filter { it.fresh }.map { it.id }
            say.visibility = if (able) View.VISIBLE else View.GONE; buttons()
            val down = first || new || scroll.at >= scroll.end - 4
            if (first || before != l || again) show(rows(l)); if (down) scroll.to(scroll.end); first = false; invalidate()
        }
    }
    private val fresh = HashSet<Long>()

    private fun stay() { scroll.to(scroll.end); invalidate() }
    private fun place() { say.translationY = FOOT - lift - say.height; invalidate() }
    override fun lift(px: Int) { val down = scroll.at >= scroll.end - 4; super.lift(px); place(); if (down) stay() }

    private fun buttons() = foot.set {
        this.start = Foot.Start.BACK; onStart = { pages.back() }; onDots = { pages.menu() }; dots = true
        left = if (talk.canAttach) Act("Attach", "paperclip") { attach() } else null
        right = if (canSay) Act("Send", "paper-plane-right", on = !say.empty) { sent() } else Act("Open", "arrow-square-out") { talk.title() }
    }
    private fun attach() = pages.push(AttachPage(context, this) { say.add(it) })

    // ---- Compose panel

    private var none = true
    override fun written() { keep(); if (say.why != null) say.why = null; if (say.empty != none) { none = say.empty; buttons() } }
    override fun grown() { val down = scroll.at >= scroll.end - 4; place(); show(rows); if (down) stay() }
    override fun up() { pages.requestFocus(); if (hints.isNotEmpty()) { chipAt = 0; invalidate() } else rows.lastOrNull { it.lights }?.let { light(it.key) } ?: toHead() }
    override fun down() { pages.requestFocus(); say.leave(); foot.enter(); at = On.FOOT; invalidate() }
    override fun hold() { pages.requestFocus() }
    override fun look(b: Bit) = Attached.open(pages, b)
    override fun sent() = send(say.text.trim())

    private fun send(words: String, files: List<Uri> = say.files) {
        if (words.isEmpty() && files.isEmpty()) return
        say.put(""); say.why = null; talk.draft = null; none = true; hints = emptyList(); buttons(); say.enter(); place()
        Desk.work.execute {
            val no = talk.send(words, files)
            post { if (no != null) { if (say.empty) { say.put(words, files); keep(); none = false; buttons() }; say.why = no }; Notices.changed.toList().forEach { it() }; load() }
        }
    }

    // ---- Messages

    /** Messages from one sender within five minutes share a card. */
    private fun joins(a: Line, b: Line) = a.mine == b.mine && a.who == b.who && b.time - a.time < 5 * 60_000L && a.state != State.FAILED && b.state != State.FAILED && DateFormat.format("D y", a.time) == DateFormat.format("D y", b.time)

    private fun rows(l: List<Line>): List<Row> {
        val out = ArrayList<Row>(); var day = ""; val format = DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMM")
        for ((n, m) in l.withIndex()) {
            val d = DateFormat.format(format, Date(m.time)).toString()
            if (d != day) { out += Day(d); day = d }
            val before = l.getOrNull(n - 1)?.let { joins(it, m) } == true; val after = l.getOrNull(n + 1)?.let { joins(m, it) } == true
            val words = m.text.isNotEmpty() || m.waits || m.bits.isEmpty(); val all = m.bits.size + if (words) 1 else 0
            for ((i, b) in m.bits.withIndex()) out += Said(m, b, i, before || i > 0, after || i < all - 1)
            if (words) out += Said(m, null, m.bits.size, before || m.bits.isNotEmpty(), after)
        }
        return out
    }

    private class Day(val words: String) : Row("day $words", 58f) {
        override val lights get() = false; override val stays get() = false; override val own get() = true
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) { val p = middle; p.color = if (l.colors.bright) 0xFF646464.toInt() else 0xFF9E9E9E.toInt(); c.drawText(words, W / 2, y + 38f, p) }
        companion object { val middle = Look.text(23.7f, Look.regular, 0, Paint.Align.CENTER) }
    }

    /** One part of a card, text or an attachment. [up] and [down] mean the card continues above or below. */
    private inner class Said(val m: Line, val bit: Bit?, n: Int, val up: Boolean, val down: Boolean) : Row("line ${m.id} $n", tallOf(m, bit, up, down)) {
        override val own get() = true
        override val name get() = bit?.name ?: m.text
        private val leads = n == 0
        override fun open() { if (m.state == State.FAILED) ask(m) else if (m.waits) bring(m) else if (bit != null) Attached.open(pages, bit) else follow(m.text) }
        override fun acts() = listOfNotNull(
            if (m.waits) Act("Download", "download-simple") { bring(m) } else null,
            if (bit != null) Act("Open", "arrow-square-out", "O") { Attached.open(pages, bit) } else null,
            if (bit != null) Act("Save", "save", "V") { Attached.save(pages, bit) } else null,
            if (bit == null && m.text.isNotEmpty()) Act("Copy", "copy", "C") { Notices.copy(context, m.text); pages.toast.say("Copied") } else null,
            if (bit == null) Notices.codeIn(m.text)?.let { code -> Act("Copy $code", "copy") { Notices.copy(context, code); pages.toast.say("Copied") } } else null,
            if (m.state == State.FAILED) Act("Send Again", "resend") { again(m) } else null,
            if (!m.waits) Act("Forward", "arrow-bend-up-right", "F") { pages.push(ToPage(context, m.text, m.bits.map { it.at })) } else null,
            if (bit != null) Act("Share", "share-network") { context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(bit.type).putExtra(Intent.EXTRA_STREAM, bit.at).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null), Go.plain()) } else null,
            Act("Delete", "trash", "Del", last = true) { Desk.work.execute { talk.drop(m); post { load() } } },
        )

        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val bright = l.colors.bright; val p = l.paint
            val x = if (m.mine) 16f else 72f; val end = if (m.mine) 608f else 640f
            val t = if (up) y else y + OUT; val foot = if (down) y + tall else y + tall - OUT
            if (!m.mine && !up) {
                val f = m.face ?: talk.face
                if (f != null) Type.face(c, f, 640f, t, 72f)
                else { p.color = if (bright) 0xFFB4C8CD.toInt() else 0xFF2A2A2A.toInt(); c.drawRect(640f, t, 712f, t + 72f, p); Look.icon(c, "user-fill", 676f, t + 38f, 56f, if (bright) Color.WHITE else 0xFF6E6E6E.toInt()) }
            }
            p.color = if (lit) Look.FOCUS else if (bright) Color.WHITE else 0xFF323232.toInt(); c.drawRect(x, t, end, if (down) kotlin.math.ceil(foot) else foot, p)
            if (presses(key)) { p.color = 0x1A808080; c.drawRect(x, t, end, foot, p) }
            val soft = if (lit) 0xD0FFFFFF.toInt() else if (bright) 0xFF646464.toInt() else 0xFFBDBDBD.toInt(); val ink = if (lit) Color.WHITE else if (bright) 0xFF121212.toInt() else Color.WHITE
            val side = if (m.mine) 0xFF969696.toInt() else 0xFF0092CC.toInt()
            var ty = t + if (up) 0f else if (m.mine) 12f else 14f
            if (leads) {
                if (m.mine) Look.icon(c, when (m.state) { State.FAILED -> "warning-circle"; State.SENDING -> "clock"; State.DELIVERED -> "checks"; else -> "check" }, x + 24f, ty + 20f, 28f, if (m.state == State.FAILED && !lit) 0xFFE8302F.toInt() else soft)
                else if (m.id in fresh) { p.color = if (lit) Color.WHITE else Look.ACCENT; c.drawCircle(x + 24f, ty + 20f, 7f, p) }
            }
            val tx = x + INSET
            if (bit != null) {
                val b = names(bit)
                if (bit.shown) {
                    p.color = Color.BLACK; c.drawRect(tx, ty, tx + 240f, ty + 240f, p); val pic = pictures[bit.at]
                    if (pic != null) { val s = min(240f / pic.width, 240f / pic.height); val w = pic.width * s; val h = pic.height * s; box.set(tx + (240f - w) / 2, ty + (240f - h) / 2, tx + (240f + w) / 2, ty + (240f + h) / 2); c.drawBitmap(pic, null, box, smooth) } else shot(bit)
                    if (bit.film) Look.icon(c, "play-fill", tx + 120f, ty + 120f, 72f, Color.WHITE)
                    b.paint.color = soft; c.save(); c.translate(tx + 248f, ty + 4f); b.draw(c); c.restore()
                } else {
                    Look.icon(c, bit.icon, tx + 32f, ty + 32f, 60f, soft)
                    b.paint.color = soft; c.save(); c.translate(tx + 72f, ty + max(0f, (64f - b.height) / 2)); b.draw(c); c.restore()
                }
                ty += bodyOf(m, bit)
            } else {
                val b = body(m); b.paint.color = if (m.waits) soft else ink; b.paint.linkColor = if (lit) Color.WHITE else Look.ACCENT
                c.save(); c.translate(tx, ty); b.draw(c); c.restore(); ty += bodyOf(m, null)
            }
            if (down) return
            if (m.state == State.FAILED) { bad.color = if (lit) Color.WHITE else if (bright) Color.RED else 0xFFFF5A50.toInt(); c.drawText("Not sent", tx, ty + 30f, bad); ty += 40f }
            var sx = tx
            if (talk.group && !m.mine && m.who.isNotEmpty()) { whoIn.color = if (lit) Color.WHITE else side; val s = Look.short(m.who, whoIn, 340f); c.drawText(s, 0, s.length, sx, ty + 22f, whoIn); sx += whoIn.measureText(s, 0, s.length) + 12f }
            stamp.color = soft; c.drawText(DateFormat.getTimeFormat(context).format(Date(m.time)), sx, ty + 22f, stamp)
            p.color = side; c.drawRect(x, foot - 3f, end, foot, p)
        }
    }

    private val box = android.graphics.RectF(); private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)
    private val stamp = Look.text(23.7f, Look.regular, 0); private val whoIn = Look.text(23.7f, Look.semibold, 0); private val bad = Look.text(31.7f, Look.italic, 0)
    private val bodies = HashMap<Pair<String, Boolean>, StaticLayout>()
    private fun wide(m: Line) = (if (m.mine) 592f else 568f) - INSET - 14f
    private fun body(m: Line): StaticLayout {
        val t = if (m.waits) (if (m.id in coming) "Downloading" else "Message not downloaded") else m.text
        return bodies.getOrPut(t to m.mine) {
            val s = android.text.SpannableString(t); Linkify.addLinks(s, Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES or Linkify.PHONE_NUMBERS)
            StaticLayout.Builder.obtain(s, 0, s.length, Look.text(31.7f, if (m.waits) Look.italic else Look.regular, 0), wide(m).toInt()).build()
        }
    }
    private val called = HashMap<String, StaticLayout>()
    private fun names(b: Bit): StaticLayout = called.getOrPut(b.name + b.shown) { StaticLayout.Builder.obtain(b.name, 0, b.name.length, Look.text(27.7f, Look.regular, 0), if (b.shown) 256 else 420).setMaxLines(if (b.shown) 6 else 2).setEllipsize(android.text.TextUtils.TruncateAt.END).build() }
    private fun bodyOf(m: Line, b: Bit?) = if (b == null) max(40f, body(m).height.toFloat()) else if (b.shown) 248f else max(72f, names(b).height + 8f)
    private fun tallOf(m: Line, b: Bit?, up: Boolean, down: Boolean) =
        (if (up) 0f else OUT + if (m.mine) 12f else 14f) + bodyOf(m, b) + if (down) 16f else 28f + 21f + 3f + OUT + (if (m.state == State.FAILED) 40f else 0f)

    private val pictures = HashMap<Uri, Bitmap>(); private val asked = HashSet<Uri>()
    private fun shot(b: Bit) { if (asked.add(b.at)) Desk.work.execute { Attached.shot(context, b, 480)?.let { s -> post { pictures[b.at] = s; invalidate() } } } }

    private fun bring(m: Line) {
        if (!coming.add(m.id)) return
        show(rows(lines)); Desk.work.execute { try { talk.fetch(m) } catch (e: Exception) { android.util.Log.w(dev.tenshell.system.TAG, "mms", e) } }
        postDelayed({ if (coming.remove(m.id)) show(rows(lines)) }, 60_000)
    }

    /** Opens the first link, email address or phone number in the text. */
    private fun follow(t: String) {
        val s = android.text.SpannableString(t)
        if (!Linkify.addLinks(s, Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES or Linkify.PHONE_NUMBERS)) return
        val u = s.getSpans(0, s.length, android.text.style.URLSpan::class.java).minByOrNull { s.getSpanStart(it) }?.url ?: return
        try { context.startActivity(Intent(if (u.startsWith("tel:")) Intent.ACTION_DIAL else Intent.ACTION_VIEW, Uri.parse(u)), Go.plain()) } catch (e: Exception) {}
    }
    private fun ask(m: Line) = pages.dialog.ask("Not Sent", "Send this message again?", Act("Cancel") {}, Act("Send") { again(m) })
    private fun again(m: Line) = Desk.work.execute { talk.again(m); post { load() } }

    // ---- Header and footer drawing

    override fun bar(c: Canvas) {
        // The conversation header has its own background.
        head(c, HEAD)
        if (at == On.HEAD) { fill.color = Look.FOCUS; c.drawRect(0f, BAR, W, HEAD - 4f, fill) }
        who.color = if (at == On.HEAD) Color.WHITE else colors.text
        // A long name is drawn smaller before it is shortened.
        who.textSize = 35.6f; val w = who.measureText(talk.name); if (w > 480f) who.textSize = max(20f, 35.6f * 480f / w)
        val t = Look.short(talk.name, who, 482f)
        c.drawText(t, 0, t.length, W / 2, if (talk.sub.isEmpty()) 95f else 78f, who)
        if (talk.sub.isNotEmpty()) { under.color = if (at == On.HEAD) 0xD0FFFFFF.toInt() else colors.second; c.drawText(talk.sub, W / 2, 108f, under) }
        val f = talk.face
        if (f != null) Type.face(c, f, W - 78f, 46f, 72f)
        else { fill.color = if (colors.bright) 0xFFD2D2D2.toInt() else 0xFF3C3C3C.toInt(); c.drawRect(W - 78f, 46f, W - 6f, 118f, fill); Look.icon(c, if (talk.group) "users-fill" else "user-fill", W - 42f, 84f, 56f, if (colors.bright) Color.WHITE else 0xFF787878.toInt()) }
        if (canSay) answers(c)
    }

    override fun ground(c: Canvas) { fill.color = groundOf(colors.bright); c.drawRect(0f, HEAD, W, H, fill) }

    private var chips = listOf<Pair<Float, Float>>()
    private var chipAt = -1
    /** Suggested replies. */
    private fun answers(c: Canvas) {
        if (hints.isEmpty()) return
        val cy = low - 64f; var x = 18f; val at = ArrayList<Pair<Float, Float>>()
        for ((n, h) in hints.withIndex()) {
            val t = Look.short(h, chip, 300f); val w = chip.measureText(t, 0, t.length) + 44f
            if (x + w > W - 12f) break
            fill.color = if (n == chipAt) Look.FOCUS else if (colors.bright) 0xFFEFEFEF.toInt() else 0xFF323232.toInt(); c.drawRoundRect(x, cy, x + w, cy + 56f, 3f, 3f, fill)
            chip.color = if (n == chipAt) Color.WHITE else colors.text; c.drawText(t, 0, t.length, x + 22f, cy + 38f, chip)
            at += x to x + w; x += w + 10f
        }
        chips = at
    }

    private fun title() { if (talk.people.size > 1) pages.push(PeoplePage(context, talk.people)) else talk.title() }

    override fun tap(x: Float, y: Float) {
        when {
            y in BAR..HEAD -> title()
            canSay && hints.isNotEmpty() && y in low - 72f..low -> chips.indexOfFirst { x >= it.first && x <= it.second }.let { if (it >= 0) send(hints[it], emptyList()) }
            else -> super.tap(x, y)
        }
    }
    override fun lets(x: Float, y: Float) = !(canSay && y > low && y < FOOT - lift)

    // ---- Keys, typing goes into the text field

    override fun toFoot() { chipAt = -1; if (hints.isNotEmpty() && canSay && at != On.NONE) { at = On.NONE; chipAt = 0; pages.requestFocus() } else if (canSay) { at = On.NONE; say.enter() } else super.toFoot(); invalidate() }
    override fun toHead() { at = On.HEAD; invalidate() }

    override fun key(code: Int, e: KeyEvent): Boolean {
        if (chipAt >= 0) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_LEFT -> chipAt = max(0, chipAt - 1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> chipAt = min(chips.size - 1, chipAt + 1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { val n = chipAt; chipAt = -1; say.enter(); send(hints[n], emptyList()) }
                KeyEvent.KEYCODE_DPAD_DOWN -> { chipAt = -1; say.enter() }
                KeyEvent.KEYCODE_DPAD_UP -> { chipAt = -1; rows.lastOrNull { it.lights }?.let { light(it.key) } ?: toHead() }
                else -> { chipAt = -1; say.enter(); return say.field.dispatchKeyEvent(e) }
            }
            invalidate(); return true
        }
        if (canSay && say.inside) return say.key(code, e)
        if (at == On.FOOT && code == KeyEvent.KEYCODE_DPAD_UP && canSay) { foot.light(-1); at = On.NONE; say.enter(); return true }
        if (at == On.HEAD && (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER)) { if (e.repeatCount == 0) title(); return true }
        if (canSay && e.unicodeChar >= 32) { at = On.NONE; foot.light(-1); say.enter(); return say.field.dispatchKeyEvent(e) }
        return super.key(code, e)
    }

    override fun acts(): List<Act> = listOfNotNull(if (talk.people.size > 1) Act("Participants", "users") { title() } else null) + talk.acts() + Act("Delete Conversation", "trash", last = true) { say.put(""); val p = pages.beneath; pages.pop(); p?.postDelayed({ p.erase(talk.key) }, 280) }
    override fun restyle() { super.restyle(); say.restyle() }

    companion object {
        const val HEAD = 128f; private const val INSET = 48f; private const val OUT = 5f
        fun groundOf(bright: Boolean) = if (bright) 0xFFCAE0E5.toInt() else Color.BLACK
    }
}

/** The participants of a conversation. */
class PeoplePage(context: Context, private val numbers: List<String>) : ListPage(context) {
    override val name = "Participants"
    override val searches get() = false
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() } } }
    override fun came() = Desk.work.execute {
        val l = numbers.map { it to People.of(context, it) }
        post { show(l.map { (n, one) ->
            fun open() { if (one != null) Cards.view(pages, one.id) else Cards.add(pages, n) }
            Item("p$n", "user-fill", HubPage.GREY, one?.name ?: People.nice(n), if (one != null) "${one.kind}  ${People.nice(n)}" else "", face = one?.face, ticks = false, held = { listOf(
                Act("Call", "phone", "L") { dev.tenshell.phone.Dial.call(context, n) }, Act("Text", "chat-circle-text", "M") { Desk.work.execute { val t = SmsTalk.to(context, listOf(n)); post { pages.push(TalkPage(context, t)) } } },
                Act(if (one != null) "View Contact" else "Add to Contacts", if (one != null) "contact-open" else "contact-add") { open() }, Act("Copy Number", "copy") { Notices.copy(context, n); pages.toast.say("Copied") }) }) { open() }
        }) }
    }
}

/** An activity that hosts pages. [seen] is true while it is visible. */
interface Attaches { val seen: Boolean }
