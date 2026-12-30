package dev.tenshell.hub

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.view.KeyEvent
import dev.tenshell.kit.Act
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.Item
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Mate
import dev.tenshell.kit.Row
import dev.tenshell.kit.Tick
import dev.tenshell.kit.Whom
import dev.tenshell.people.Cards
import dev.tenshell.people.ChoosePage
import dev.tenshell.system.Go

/** What to write with. */
class ComposePage(context: Context) : ListPage(context) {
    override val name = "Compose"
    override val searches get() = false
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() } } }
    override fun came() = Desk.work.execute {
        val recent = try { SmsTalk.all(context).take(4) } catch (e: Exception) { emptyList() }
        val out = ArrayList<Row>()
        if (recent.isNotEmpty()) { out += Band("Suggestions"); for (t in recent) { val s = SmsTalk(context, t.id, t.numbers); out += Item("t${t.id}", "chat-circle-text-fill", HubItems.BLUE, s.name.ifEmpty { "Unknown" }, s.sub, face = s.face, ticks = false) { pages.push(TalkPage(context, s)) } } }
        out += Band("Compose with")
        out += Item("text", "chat-circle-text-fill", HubItems.BLUE, "Text Message", "", ticks = false) { pages.push(ToPage(context)) }
        val boxes = dev.tenshell.mail.Letters.of(context).boxes()
        for (b in boxes) out += Item("box${b.id}", "envelope-simple-fill", HubItems.GOLD, if (boxes.size > 1) b.label else "Email", b.address, ticks = false) { pages.push(dev.tenshell.mail.WritePage(context, b.id)) }
        if (boxes.isEmpty()) out += Item("mail", "envelope-simple-fill", HubItems.GOLD, "Email", "", ticks = false) { pages.push(dev.tenshell.mail.AddPage(context)) }
        val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        for (r in context.packageManager.queryIntentActivities(mail, 0)) if (r.activityInfo.packageName != context.packageName) out += Item("mail${r.activityInfo.packageName}", "envelope-fill", HubItems.GOLD, r.loadLabel(context.packageManager).toString(), "", ticks = false) { context.startActivity(mail.setPackage(r.activityInfo.packageName), Go.plain()) }
        post { show(out) }
    }
    override fun letter(code: Int, e: KeyEvent): Boolean { if (code == KeyEvent.KEYCODE_M) { pages.push(ToPage(context)); return true }; if (code == KeyEvent.KEYCODE_E) { rows.firstOrNull { it.key.startsWith("box") || it.key == "mail" }?.open(); return true }; return super.letter(code, e) }
}

/** BB10's new message: to whom, and the panel to write it in. Several are one conversation, or each has their own. */
class ToPage(context: Context, private val body: String = "", private val files: List<Uri> = emptyList(), private val first: List<String> = emptyList()) : FormPage(context), Composer.Out {
    override val name = "New Message"
    override val accept = "Send"
    private val say = Composer(context, "Enter a message", true, this)
    private var together = true; private val tick = Tick("Group Conversation", true) { together = it }
    private val to: Whom = Whom(context, "To", 94f, ::find, ::mate, ::held, ::more) { turned() }
    private var begun = false; private var sending = false
    override val ready get() = !sending && !say.empty && (to.list.isNotEmpty() || to.words.isNotEmpty()) && to.list.all { it.good }
    override val changed get() = !sending && (to.list.isNotEmpty() || to.words.isNotEmpty() || !say.empty)
    override val bottomEdge get() = FOOT - lift - if (solo == null) say.height else 0

    init {
        parts += to; put(say, 0, 0, W.toInt(), LayoutParams.WRAP_CONTENT)
        foot.set { left = Act("Attach", "paperclip") { pages.push(AttachPage(context, this@ToPage) { say.add(it) }) }; dots = true; onDots = { pages.menu() } }
    }
    override fun came() {
        if (begun) { if (to.list.isEmpty()) stand(to.type) else say.enter(); return }
        begun = true; to.put(first.map(::mate)); arrange(); say.put(body, files); stand(to.type)
    }
    override fun ground(c: android.graphics.Canvas, y: Float) { if (solo == null) { fill.color = TalkPage.groundOf(colors.bright); c.drawRect(0f, y, W, H, fill) } else { fill.color = if (colors.bright) 0xFFF2F2F2.toInt() else 0xFF1C1C1C.toInt(); c.drawRect(0f, y, W, H, fill) } }
    private fun turned() {
        val many = to.list.size > 1
        if (many != (tick in parts)) { if (many) parts += tick else parts -= tick; arrange() }
        val hide = if (solo == null) android.view.View.VISIBLE else android.view.View.INVISIBLE; if (say.visibility != hide) { say.visibility = hide; edge() }
        invalidate()
    }
    override fun lift(px: Int) { super.lift(px); place() }
    private fun place() { say.translationY = FOOT - lift - say.height }

    override fun written() { say.why = null; invalidate() }
    override fun grown() { place(); edge() }
    override fun up() { say.leave(); upFrom() }
    override fun down() { say.leave(); downFrom() }
    override fun hold() { pages.requestFocus() }
    override fun look(b: Bit) = Attached.open(pages, b)
    override fun sent() { if (ready) save() else if (to.list.isEmpty()) stand(to.type) }
    override fun beneath(): Boolean { if (solo != null) return false; say.enter(); return true }
    override fun key(code: Int, e: KeyEvent): Boolean {
        if (say.inside) return say.key(code, e)
        // Typed while something else is stood on: it is the message.
        if (solo == null && !to.type.isFocused && e.unicodeChar >= 32) { rest(); say.enter(); return say.field.dispatchKeyEvent(e) }
        return super.key(code, e)
    }
    override fun restyle() { super.restyle(); say.restyle() }
    override fun acts() = listOf(Act("Attach", "paperclip") { pages.push(AttachPage(context, this) { say.add(it) }) }, Act("Send", "paper-plane-right", on = ready) { save() }, Act("Cancel", "cancel") { cancel() })

    // ---- whom

    private fun mate(t: String): Mate {
        val good = t.count(Char::isDigit) > 2 && t.none(Char::isLetter); val one = if (good) People.of(context, t) else null
        return Mate(t, one?.name ?: if (good) People.nice(t) else t, one?.kind.orEmpty(), one?.face, good)
    }
    private fun find(q: String, got: (List<Mate>) -> Unit) = Desk.work.execute {
        val out = ArrayList<Mate>(); val seen = HashSet<String>()
        try {
            context.contentResolver.query(Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(q)), arrayOf("display_name", "data1", "data2", "data3", "photo_thumb_uri"), null, null, "display_name")?.use { c ->
                while (c.moveToNext() && out.size < 30) {
                    val n = c.getString(1) ?: continue; val who = c.getString(0) ?: n; if (!seen.add(who + n.filter(Char::isDigit))) continue
                    out += Mate(n, who, ContactsContract.CommonDataKinds.Phone.getTypeLabel(resources, c.getInt(2), c.getString(3)).toString(), c.getString(4)?.let { People.face(context, Uri.parse(it)) })
                }
            }
        } catch (e: Exception) {}
        if (q.count(Char::isDigit) > 2 && q.none(Char::isLetter) && out.none { it.at.filter(Char::isDigit) == q.filter(Char::isDigit) }) out.add(0, mate(q))
        post { got(out) }
    }
    private fun held(m: Mate): List<Act> { val one = People.of(context, m.at); return listOf(if (one != null) Act("View Contact", "contact-open") { Cards.view(pages, one.id) } else Act("Add to Contact", "contact-add") { Cards.add(pages, m.at) }) }
    private fun more() = pages.push(ChoosePage(context, "To") { p ->
        val l = p.numbers.filter { it.speaks }
        if (l.size == 1) to.add(mate(l[0].number)) else post { pages.menu.open(l.map { n -> Act("${n.kind}  ${People.nice(n.number)}", "phone") { to.add(mate(n.number)) } }) }
    })

    // ---- sent, or kept

    override fun save() {
        to.settle(); if (!ready) { invalidate(); return }
        val l = to.list.map { it.at }; val words = say.text.trim(); val with = say.files; val one = together || l.size == 1; sending = true
        Desk.work.execute {
            val talks = if (one) listOf(SmsTalk.to(context, l)) else l.map { SmsTalk.to(context, listOf(it)) }
            var no: String? = null; for (t in talks) t.send(words, with)?.let { no = it }
            post {
                Notices.changed.toList().forEach { it() }
                if (no != null) { sending = false; say.why = no; invalidate() } else if (one) pages.swap(TalkPage(context, talks[0])) else { pages.pop() }
            }
        }
    }
    override fun cancel() {
        if (!changed) { pages.pop(); return }
        to.settle(); val l = to.list.filter { it.good }.map { it.at }
        if (l.isEmpty() || say.empty) pages.dialog.ask("Changes made!", "Discard unsaved changes?", Act("Cancel") {}, Act("Discard") { pages.pop() })
        else pages.dialog.ask("Changes made!", "Discard unsaved changes?", Act("Discard") { pages.pop() }, Act("Save") { val d = Draft(say.text, say.files, l); Desk.work.execute { SmsTalk.to(context, l).draft = d; post { Notices.changed.toList().forEach { it() }; pages.pop() } } }, Act("Cancel") {})
    }
}
