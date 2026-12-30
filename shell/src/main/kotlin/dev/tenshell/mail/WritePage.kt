package dev.tenshell.mail

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.provider.ContactsContract
import android.view.KeyEvent
import dev.tenshell.hub.Attached
import dev.tenshell.hub.AttachPage
import dev.tenshell.hub.Bit
import dev.tenshell.hub.People
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.Item
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Mate
import dev.tenshell.kit.Part
import dev.tenshell.kit.Stop
import dev.tenshell.kit.Row
import dev.tenshell.kit.Whom
import dev.tenshell.people.Cards
import dev.tenshell.people.ChoosePage
import dev.tenshell.texts.Files
import dev.tenshell.ui.Look
import java.io.File

/**
 * BB10's sheet to write a letter. [l] and [b]: the letter it is about; [how]: 0 it is that letter itself, taken up again,
 * 1 answers it, 2 answers all of it, 3 passes it on.
 */
class WritePage(
    context: Context, private val start: Long?, private val l: Letter? = null, private val b: Body? = null, private val how: Int = 0,
    private val to: List<Whose> = emptyList(), private val cc: List<Whose> = emptyList(), private val bcc: List<Whose> = emptyList(), private val about: String = "", private val says: String = "", private val files: List<Uri> = emptyList(),
) : FormPage(context) {
    override val name = if (l == null || how == 0) "Compose" else listOf("Reply", "Reply All", "Forward")[how - 1]
    override val accept = "Send"
    private var boxes = listOf<Box>(); private var box: Box? = null
    private var rank = if (how == 0) l?.rank ?: 0 else 0
    private var touched = false; private var sending = false; private var begun = false
    private var quote: Quoted? = null; private var html: String? = null; private var said: String = ""
    /** Pictures in the letter that is passed on or answered. */
    private val inside = ArrayList<Kept>()
    private val with = ArrayList<With>()

    private fun row(label: String, deep: Float): Whom { lateinit var w: Whom; w = Whom(context, label, deep, ::find, ::mate, ::held, { more { w.add(it) } }) { touch() }; return w }
    private val a = row("To", 94f); private val c = row("Cc", 93f); private val bc = row("Bcc", 93f)
    private lateinit var subject: Named; private lateinit var words: Words
    private val all get() = listOf(a, c, bc)
    override val ready get() = !sending && box != null && all.any { it.list.isNotEmpty() || Whose.good(it.words) } && all.all { r -> r.list.all { it.good } } && with.none { it.step != null }
    override val changed get() = touched && !sending
    private fun touch() { if (begun) touched = true; invalidate() }

    override fun came() {
        if (this::words.isInitialized) { stand(if (a.list.isEmpty()) a.type else words.field); return }
        val own = how == 0 && l != null; val mine = { boxes.firstOrNull { it.id == (l?.box ?: start) } ?: boxes.firstOrNull() }
        Desk.work.execute {
            val some = Letters.of(context).boxes()
            post {
                boxes = some; box = mine(); val me = box?.address.orEmpty()
                val (t, k) = when { own -> l!!.to to l.cc; how == 1 -> Answer.to(l!!, me) to emptyList(); how == 2 -> Answer.all(l!!, me); else -> to to cc }
                a.put(t.map(::mate)); c.put(k.map(::mate)); (if (own) l!!.bcc else bcc).let { if (it.isNotEmpty()) bc.put(it.map(::mate)) }
                subject = Named(context, "Subject", when { own -> l!!.subject; how > 0 -> Answer.named(l!!.subject, how == 3); else -> about }) { touch() }
                var text = says; val sign = box?.let(Answer::sign).orEmpty()
                if (own) {
                    // What was answered in it stands under its own words again.
                    text = b!!.text; val at = text.indexOf(MARK); val h = b.html?.indexOf(CUT) ?: -1
                    if (at >= 0 && h >= 0) { said = text.substring(at); html = b.html!!.substring(h).substringBefore("</body>"); text = text.substring(0, at).trimEnd() }
                } else { text += sign; if (how > 0) { said = Answer.text(l!!, b!!); html = Answer.html(l, b) } }
                words = Words(context, text, { bottomEdge - TOP - (parts.takeWhile { it !== words }.sumOf { it.tall.toDouble() }.toFloat()).coerceAtMost(bottomEdge - TOP - 160f) }) { touch() }
                html?.let { quote = Quoted(it) { quote = null; html = null; said = ""; inside.clear(); touch(); lay() } }
                if (l != null && (own || how == 3)) for (k in b!!.pieces.filter { it.piece.cid == null }) with += old(k)
                if (l != null && html != null) for (k in b!!.pieces.filter { it.piece.cid != null }) { val n = inside.size; inside += k; if (k.file == null) Post.fetch(l, k, {}) { f -> if (f != null && n < inside.size) inside[n] = Kept(k.id, k.piece, f) } }
                lay(); bar(); for (f in files) attach(f)
                stand(if (a.list.isEmpty() || how == 3) a.type else words.field); begun = true
                if (box == null) pages.toast.say("No email account")
            }
        }
    }
    private fun lay() {
        parts.clear()
        if (boxes.size > 1) parts += from ?: Choice("From", boxes.map { it.address }, boxes.indexOf(box).coerceAtLeast(0)) { box = boxes[it]; touch() }.also { from = it }
        parts += a; parts += c; if (bcc_ || bc.list.isNotEmpty()) parts += bc; parts += subject; parts += with; parts += words; quote?.let { parts += it }
        arrange()
    }
    private var from: Part? = null; private var bcc_ = false

    private fun bar() = foot.set { start = Foot.Start.NONE; main = Act("Attach", "paperclip") { pages.push(AttachPage(context, this@WritePage) { attach(it) }) }; right = Act("Importance", "exclamation-mark-bold") { pages.push(RankPage(context, rank) { rank = it; touch() }) }; dots = true; onDots = { pages.menu() } }
    override fun acts() = listOf(
        Act("Attach", "paperclip") { pages.push(AttachPage(context, this) { attach(it) }) }, Act("Importance", "exclamation-mark-bold") { pages.push(RankPage(context, rank) { rank = it; touch() }) },
        if (bcc_ || bc.list.isNotEmpty()) Act("Remove Bcc", "minus") { bcc_ = false; bc.put(emptyList()); lay(); stand(a.type) } else Act("Add Bcc", "plus") { bcc_ = true; lay(); stand(bc.type) },
        Act("Save", "floppy-disk", on = box != null) { keep() }, Act("Send", "paper-plane-right", on = ready) { save() },
    )

    // ---- what goes with it

    private fun attach(u: Uri) = Desk.work.execute {
        val k = Attached.keep(context, u); val x = k?.let { Attached.of(context, it) }; val size = try { k?.let { context.contentResolver.openAssetFileDescriptor(it, "r")?.use { d -> d.length } } } catch (e: Exception) { null } ?: 0L
        post { if (x == null) pages.toast.say("Not attached") else { with += With(x.name, x.type, size, { Attached.open(pages, x) }, ::away).apply { open = { context.contentResolver.openInputStream(x.at)!! } }; touch(); lay() } }
    }
    private fun old(k: Kept): With {
        val w = With(k.piece.name, k.piece.type, k.file?.length() ?: k.piece.size, { x -> x.open?.let { _ -> kept[x]?.let { Attached.open(pages, Bit(Files.uri(it), k.piece.type, k.piece.name)) } } }, ::away)
        fun here(f: File) { kept[w] = f; w.size = f.length(); w.open = { f.inputStream() }; w.step = null }
        if (k.file != null) here(k.file) else { w.step = 0f; Post.fetch(l!!, k, { w.step = it; invalidate() }) { f -> if (f != null) here(f) else if (w in with) { with -= w; pages.toast.say("${k.piece.name} not attached"); lay() }; invalidate() } }
        return w
    }
    private val kept = HashMap<With, File>()
    private fun away(w: With) { with -= w; touch(); lay(); stand(words.field) }

    // ---- whom

    private fun mate(w: Whose): Mate { val one = People.of(context, w.at); return Mate(w.at, one?.name ?: w.called, "", one?.face, Whose.good(w.at)) }
    private fun mate(t: String): Mate = Whose.written(t)?.let(::mate) ?: Mate(t, t, good = false)
    private fun find(q: String, got: (List<Mate>) -> Unit) = Desk.work.execute {
        val out = ArrayList<Mate>(); val seen = HashSet<String>()
        try {
            context.contentResolver.query(Uri.withAppendedPath(ContactsContract.CommonDataKinds.Email.CONTENT_FILTER_URI, Uri.encode(q)), arrayOf("display_name", "data1", "data2", "data3", "photo_thumb_uri"), null, null, "display_name")?.use { c ->
                while (c.moveToNext() && out.size < 30) {
                    val at = c.getString(1)?.trim() ?: continue; if (!seen.add(at.lowercase())) continue
                    out += Mate(at, c.getString(0) ?: at, ContactsContract.CommonDataKinds.Email.getTypeLabel(resources, c.getInt(2), c.getString(3)).toString(), c.getString(4)?.let { People.face(context, Uri.parse(it)) }, Whose.good(at))
                }
            }
        } catch (e: Exception) {}
        for (w in Letters.of(context).known(q)) if (out.size < 30 && seen.add(w.at.lowercase())) out += mate(w)
        if (Whose.good(q) && seen.add(q.lowercase())) out.add(0, mate(q))
        post { got(out) }
    }
    private fun held(m: Mate): List<Act> { val one = People.of(context, m.at); return listOf(if (one != null) Act("View Contact", "user") { Cards.view(pages, one.id) } else Act("Add to Contact", "user-plus") { Cards.add(pages, m.at, m.name.takeIf { it != m.at }.orEmpty(), true) }) }
    private fun more(add: (Mate) -> Unit) = pages.push(ChoosePage(context, "Choose Contact", { true }) { p ->
        Desk.work.execute {
            val l = ArrayList<Pair<String, String>>()
            context.contentResolver.query(ContactsContract.CommonDataKinds.Email.CONTENT_URI, arrayOf("data1", "data2", "data3"), "contact_id=?", arrayOf("${p.id}"), null)?.use { c -> while (c.moveToNext()) c.getString(0)?.let { l += it to ContactsContract.CommonDataKinds.Email.getTypeLabel(resources, c.getInt(1), c.getString(2)).toString() } }
            post { if (l.isEmpty()) pages.toast.say("No email address") else if (l.size == 1) add(mate(l[0].first)) else pages.menu.open(l.map { (at, kind) -> Act("$kind  $at", "at") { add(mate(at)) } }) }
        }
    })

    // ---- sent, or kept

    private fun letter(): Mime.Letter {
        fun some(w: Whom) = w.list.map { Whose(it.name.takeIf { n -> n != it.at }.orEmpty(), it.at) }
        val b = box!!; val text = words.field.text.toString().trimEnd(); val old = html; val about = if (how == 0) l?.refs else l?.let(Answer::refs)
        return Mime.Letter(
            Whose(b.name, b.address), some(a), some(c), some(bc), subject.words, if (old != null) "$text\n\n$said" else text, old?.let { Mime.html(text) + "<br>" + it },
            with.mapNotNull { w -> w.open?.let { Mime.Sent(w.name, w.type, null, it) } } + (if (old != null) inside.toList() else emptyList()).mapNotNull { k -> k.file?.let { f -> Mime.Sent(k.piece.name, k.piece.type, k.piece.cid) { f.inputStream() } } },
            if (how == 0) about?.lastOrNull() else l?.mid, about.orEmpty(), rank,
        )
    }
    private fun away(draft: Boolean) {
        all.forEach { it.settle() }
        if (box == null || !draft && !ready) { invalidate(); return }
        val m = letter(); val was = l?.takeIf { how == 0 && (it.role == Role.DRAFTS || it.out) }; sending = true; invalidate()
        Desk.work.execute {
            val no = Post.write(box!!.id, m, draft, was, l?.takeIf { how > 0 }, how == 3)
            post { if (no != null) { sending = false; pages.toast.say(no); invalidate() } else { val under = pages.beneath; if (was != null && under is LetterPage) pages.popTo(pages.before(under) ?: under) else pages.pop(); if (pages.first === this) pages.out() } }
        }
    }
    override fun save() {
        if (subject.words.isEmpty() && !sending) pages.dialog.ask("No Subject", "Send this message without a subject?", Act("Cancel") { stand(subject.field) }, Act("Send") { away(false) }) else away(false)
    }
    private fun keep() = away(true)
    override fun cancel() {
        if (!changed) { leave(); return }
        pages.dialog.ask("Changes made!", "Discard unsaved changes?", Act("Discard") { leave() }, Act("Save") { keep() }, Act("Cancel") {})
    }
    private fun leave() { if (pages.first === this) pages.out() else pages.pop() }
    override fun key(code: Int, e: KeyEvent): Boolean = super.key(code, e) || if (e.unicodeChar >= 32 && this::words.isInitialized && solo == null) { stand(words.field); words.field.dispatchKeyEvent(e) } else false

    companion object {
        private const val MARK = "-------- Original Message --------"; private const val CUT = "<div style=\"border-top:1px solid #b5c4df"
        fun mailto(c: Context, box: Long?, u: Uri): WritePage {
            val s = u.toString().removePrefix("mailto:"); val more = s.substringAfter('?', "").split('&').filter { '=' in it }.map { it.substringBefore('=').lowercase() to Uri.decode(it.substringAfter('=')) }
            fun some(x: String) = x.split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { Whose.written(it) ?: Whose("", it) }
            fun of(k: String) = more.filter { it.first == k }.flatMap { some(it.second) }
            return WritePage(c, box, to = some(Uri.decode(s.substringBefore('?'))) + of("to"), cc = of("cc"), bcc = of("bcc"), about = more.firstOrNull { it.first == "subject" }?.second.orEmpty(), says = more.firstOrNull { it.first == "body" }?.second.orEmpty().replace("\r\n", "\n"))
        }
    }
}

/** How much it matters. */
class RankPage(context: Context, private val now: Int, private val got: (Int) -> Unit) : FormPage(context) {
    override val name = "Importance"
    override val accept = ""
    override val ready get() = false
    override fun save() {}
    override fun cancel() = pages.pop()
    override val bottomEdge get() = H
    init { foot.visibility = INVISIBLE; edge(); for ((n, w) in listOf(1 to "High", 0 to "Normal", -1 to "Low")) parts += Rank(n, w); arrange() }
    override fun came() { if (!isInTouchMode) stand(now) }

    private inner class Rank(private val n: Int, private val words: String) : Part() {
        override val tall = 88f
        override val stops get() = listOf(Stop(0f, W, 0f, 88f, key = n) { got(n); pages.pop() })
        override fun draw(c: Canvas, y: Float) {
            val lit = lights(n); val p = paint
            if (lit) { p.color = Look.FOCUS; c.drawRect(0f, y, W, y + 86f, p) } else if (presses(n)) { p.color = press; c.drawRect(0f, y, W, y + 86f, p) }
            p.color = colors.rule; c.drawRect(0f, y + 86f, W, y + 88f, p)
            ink.color = if (lit) Color.WHITE else colors.text; c.drawText(words, 16f, y + 58f, ink); if (n == now) Look.icon(c, "check-bold", 685f, y + 43f, 44f, ink.color)
        }
    }
    private companion object { val ink = Look.text(37.5f, Look.regular, 0) }
}
