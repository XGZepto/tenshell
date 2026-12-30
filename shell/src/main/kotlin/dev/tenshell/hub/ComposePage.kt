package dev.tenshell.hub

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.view.KeyEvent
import dev.tenshell.kit.Act
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Field
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Item
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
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
        val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        for (r in context.packageManager.queryIntentActivities(mail, 0)) out += Item("mail${r.activityInfo.packageName}", "envelope-fill", HubItems.GOLD, r.loadLabel(context.packageManager).toString(), "", ticks = false) { context.startActivity(mail.setPackage(r.activityInfo.packageName), Go.plain()) }
        post { show(out) }
    }
    override fun letter(code: Int, e: KeyEvent): Boolean { if (code == KeyEvent.KEYCODE_M) { pages.push(ToPage(context)); return true }; return super.letter(code, e) }
}

/** To whom: names and numbers as they are typed; several make a group. */
class ToPage(context: Context, private val body: String = "", private val picture: Uri? = null) : ListPage(context) {
    override val name = "New Message"
    override val searches get() = false
    override val top get() = TOP + 84f + if (to.isEmpty()) 0f else 48f
    override val empty get() = ""
    private val to = LinkedHashMap<String, String>()
    private val say: Field = Field(context, "Name or number") { find(it) }
    private var asked = 0

    init {
        put(say, 82, 134, 620, 56)
        say.enter = { val t = say.text.toString().trim(); if (t.isEmpty()) next() else if (t.count(Char::isDigit) > 2 && t.none(Char::isLetter)) add(t, People.nice(t)) else rows.firstOrNull { it.lights }?.open(); true }
        buttons()
    }
    private fun buttons() = foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; main = Act("Next", "arrow-right", on = to.isNotEmpty()) { next() } }
    override fun came() { say.requestFocus(); find("") }
    override fun lets(x: Float, y: Float) = true

    private fun find(q: String) {
        val turn = ++asked
        Desk.work.execute {
            val out = ArrayList<Row>(); val typed = q.trim(); val seen = HashSet<String>()
            val at = if (typed.isEmpty()) ContactsContract.CommonDataKinds.Phone.CONTENT_URI else Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(typed))
            if (typed.count(Char::isDigit) > 2 && typed.none(Char::isLetter)) out += Item("typed", "phone-fill", HubItems.BLUE, People.nice(typed), "", ticks = false) { add(typed, People.nice(typed)) }
            try {
                context.contentResolver.query(at, arrayOf("_id", "display_name", "data1", "data2", "data3", "photo_thumb_uri"), null, null, if (typed.isEmpty()) "starred DESC, sort_key LIMIT 100" else "times_used DESC")?.use { c ->
                    while (c.moveToNext()) {
                        val n = c.getString(2) ?: continue; val who = c.getString(1) ?: n
                        if (!seen.add(who + n.filter(Char::isDigit))) continue
                        val kind = ContactsContract.CommonDataKinds.Phone.getTypeLabel(resources, c.getInt(3), c.getString(4))
                        out += Item("n${c.getLong(0)}", "user-fill", HubPage.GREY, who, "$kind  ${People.nice(n)}", face = c.getString(5)?.let { People.face(context, Uri.parse(it)) }, ticks = false) { add(n, who) }
                    }
                }
            } catch (e: Exception) {}
            post { if (turn == asked) show(out) }
        }
    }

    private fun add(number: String, who: String) { to[number] = who; say.fill(""); buttons(); find(""); say.requestFocus(); invalidate() }
    private fun next() {
        if (to.isEmpty()) return
        val t = SmsTalk.to(context, to.keys.toList())
        pages.swap(TalkPage(context, t, body).also { p -> picture?.let { u -> p.post { p.attach(u) } } })
    }

    override fun bar(c: android.graphics.Canvas) {
        super.bar(c)
        fill.color = colors.surface; c.drawRect(0f, TOP, W, top, fill)
        sub.color = colors.second; c.drawText("To", 18f, 174f, sub)
        if (to.isNotEmpty()) { sub.color = dev.tenshell.ui.Look.ACCENT; val t = dev.tenshell.ui.Look.short(to.values.joinToString(", "), sub, 684f); c.drawText(t, 0, t.length, 18f, 228f, sub) }
        fill.color = colors.bandRule; c.drawRect(0f, top - 2f, W, top, fill)
    }
    private val sub = dev.tenshell.ui.Look.words(30f, dev.tenshell.ui.Look.regular, 0)

    override fun key(code: Int, e: KeyEvent): Boolean {
        if (say.isFocused) when (code) {
            KeyEvent.KEYCODE_DEL -> if (say.text.isEmpty() && to.isNotEmpty()) { to.remove(to.keys.last()); buttons(); invalidate(); return true }
            KeyEvent.KEYCODE_DPAD_DOWN -> { pages.requestFocus(); return super.key(code, e) }
            else -> return false
        } else if (e.unicodeChar >= 32) { say.requestFocus(); return say.dispatchKeyEvent(e) }
        return super.key(code, e)
    }
    override fun toHead() { at = On.NONE; say.requestFocus(); invalidate() }
}
