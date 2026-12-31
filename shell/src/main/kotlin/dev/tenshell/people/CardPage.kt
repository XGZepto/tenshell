package dev.tenshell.people

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Im
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.text.StaticLayout
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.KeyEvent
import dev.tenshell.hub.AppTalk
import dev.tenshell.hub.CallPage
import dev.tenshell.hub.Glyphs
import dev.tenshell.hub.HubItems
import dev.tenshell.hub.Notices
import dev.tenshell.hub.People
import dev.tenshell.hub.SmsTalk
import dev.tenshell.hub.Store
import dev.tenshell.hub.TalkPage
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Held
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Pages
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.phone.Calls
import dev.tenshell.phone.Dial
import dev.tenshell.system.Go
import dev.tenshell.ui.Look
import java.util.Date
import kotlin.math.roundToInt

/** Where the pages of people are opened from: they come over whatever page one is on, as cards. */
object Cards {
    fun view(pages: Pages, id: Long) = pages.push(CardPage(pages.context, id))
    /** A number or an address that is nobody's yet: whose it is, or a new contact. */
    fun add(pages: Pages, number: String, name: String = "", mail: Boolean = false) {
        val new = Given(name = name, numbers = if (mail) emptyList() else listOf(number to Phone.TYPE_MOBILE), mails = if (mail) listOf(number to Email.TYPE_HOME) else emptyList())
        pages.push(ChoosePage(pages.context, "Add to Contact", { true }, new = { pages.swap(EditPage(pages.context, null, new)) }) { p -> pages.push(EditPage(pages.context, p.id, new)) })
    }
    fun create(pages: Pages) = pages.push(EditPage(pages.context, null))
    fun share(c: Context, ids: List<Long>) = Desk.work.execute {
        val u = Card.files(c, ids) ?: return@execute
        val i = Intent(Intent.ACTION_SEND).setType(ContactsContract.Contacts.CONTENT_VCARD_TYPE).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        c.mainExecutor.execute { try { c.startActivity(Intent.createChooser(i, null), Go.plain()) } catch (e: Exception) {} }
    }
}

/** Someone's page: their picture, all there is to reach them by, and what went between you. */
class CardPage(context: Context, private var id: Long) : ListPage(context) {
    override val name get() = card?.name.orEmpty()
    override val searches get() = false
    override val empty get() = if (tab == ACTIVITY && past != null) "No Activity" else if (tab == DETAILS && card != null) "No details" else ""
    private val book = Book.of(context)
    private var card: Card? = null
    private var past: List<Past>? = null
    private var face: Bitmap? = null; private var faceOf: Uri? = null
    private var tab = DETAILS
    private var tall = 0
    /** How much of the picture shows: gone over the Activity, whole when it is pressed. */
    private val photo = Glide(TALL) { show(rows) }
    override val top get() = BAR + photo.at + 90f
    private val again: () -> Unit = { load() }

    init { colors = Look.soft(colors); buttons() }
    override fun restyle() { super.restyle(); colors = Look.soft(colors); list() }
    private fun buttons() = foot.set {
        start = Foot.Start.BACK; onStart = { pages.back() }; dots = true; onDots = { pages.menu() }
        main = Act("Edit", "pencil-simple-fill", on = card != null) { edit() }
        right = Act("Links", "link", on = card != null) { links() }
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); book.changed += again }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); book.changed -= again }
    override fun came() = load()
    override fun seen() = load()
    private fun load() = Desk.work.execute {
        val c = Card.read(context, id); val u = c?.picture
        val f = if (u == null) null else if (u == faceOf && face != null) face else People.face(context, u)
        val p = c?.let { Past.of(context, it) }
        post { if (c == null) { if (card != null && onTop) pages.back(); return@post }; card = c; face = f; faceOf = u; past = p; buttons(); list() }
    }
    private fun list() = show(if (tab == DETAILS) details() else past.orEmpty().map { ActivityRow(it) })

    private fun edit() = card?.let { pages.push(EditPage(context, it.id)) }
    private fun links() = card?.let { pages.push(LinksPage(context, it.id)) }
    private fun dear() { val c = card ?: return; book.person(id)?.let { book.dear(it, !c.dear) }; card = Card(c.id, c.key, c.name, !c.dear, c.picture, c.ring, c.raws, c.facts); invalidate() }

    // ---- what there is

    private fun details(): List<Row> {
        val c = card ?: return emptyList(); val out = ArrayList<List<Row>>()
        val n = c.of(Phone.CONTENT_ITEM_TYPE).distinctBy { People.nice(it.value) }
        val speaks = n.filter { Number(it.value, it.v[2]?.toIntOrNull() ?: 0, "").speaks }
        fun copies(f: Fact, vararg more: Act) = { more.toList() + Act("Copy", "copy") { Notices.copy(context, f.value); pages.toast.say("Copied") } }
        out += speaks.map { f -> DetailRow("call${f.id}", icon(f), 0, People.nice(f.value), "Call ${f.kind}", held = copies(f, Act("Call", "phone") { Dial.call(context, f.value) }, Act("Send Text Message", "chat-circle-text") { text(f.value) }, main(f, c))) { Dial.call(context, f.value) } }
        out += speaks.map { f -> DetailRow("text${f.id}", "chat-circle-text-fill", GOLD, People.nice(f.value), "Text ${f.kind}", held = copies(f)) { text(f.value) } }
        out += (n - speaks.toSet()).map { f -> DetailRow("fax${f.id}", "phone", 0, People.nice(f.value), f.kind, held = copies(f)) { Notices.copy(context, f.value); pages.toast.say("Copied") } }
        out += c.of(Email.CONTENT_ITEM_TYPE).distinctBy { it.value.lowercase() }.map { f -> DetailRow("mail${f.id}", "envelope-simple-fill", GOLD, f.value, "Email ${f.kind}", held = copies(f)) { mail(f.value) } }
        // What other apps can do with them: a message or a call in theirs.
        val apps = c.facts.filter { it.mime.startsWith("vnd.android.cursor.item/vnd.") && !it.mime.contains("com.google.android.apps.tachyon") && it.v[3]?.isNotBlank() == true }.mapNotNull { f -> val i = Intent(Intent.ACTION_VIEW).setDataAndType(android.content.ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, f.id), f.mime); context.packageManager.resolveActivity(i, 0)?.let { Triple(f, i, it.activityInfo.packageName) } }
        for ((app, l) in apps.groupBy { it.third }) out += l.map { (f, i) -> DetailRow("app${f.id}", "chats-fill", GOLD, f.v[3]!!, AppTalk.label(context, app), glyph = Glyphs.of(context, app)) { start(i) } }
        out += c.of(Im.CONTENT_ITEM_TYPE).map { f -> DetailRow("im${f.id}", "chats", 0, f.value, f.kind, held = copies(f)) { Notices.copy(context, f.value); pages.toast.say("Copied") } }
        out += c.of(StructuredPostal.CONTENT_ITEM_TYPE).map { f -> PlaceRow("at${f.id}", f.kind, f.value, copies(f)) { start(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(f.value.replace('\n', ' '))))) } }
        out += c.of(Website.CONTENT_ITEM_TYPE).map { f -> DetailRow("web${f.id}", "globe", Look.ACCENT, f.value, f.kind, held = copies(f)) { start(Intent(Intent.ACTION_VIEW, Uri.parse(if ("://" in f.value) f.value else "http://${f.value}"))) } }
        out += c.of(Event.CONTENT_ITEM_TYPE).map { f -> DetailRow("day${f.id}", "cake-fill", 0xFF8A3E9A.toInt(), Card.shown(f.value), f.kind, held = copies(f)) { Card.day(f.value)?.let { d -> start(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/" + next(d)))) } } }
        out += (c.of(Nickname.CONTENT_ITEM_TYPE).map { "Nickname" to it.value } + c.of(Note.CONTENT_ITEM_TYPE).map { "Notes" to it.value }).mapIndexed { n, (a, b) -> NoteRow("note$n", a, b) { listOf(Act("Copy", "copy") { Notices.copy(context, b); pages.toast.say("Copied") }) } }
        return out.filter { it.isNotEmpty() }.flatMapIndexed { n, l -> (if (n > 0) listOf(Between("between$n")) else emptyList()) + l }
    }
    private fun next(d: java.time.LocalDate): Long { val now = java.time.LocalDate.now(); var x = try { d.withYear(now.year) } catch (e: Exception) { d }; if (x < now) x = x.plusYears(1); return x.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }
    private fun icon(f: Fact) = when (f.v[2]?.toIntOrNull()) { Phone.TYPE_WORK, Phone.TYPE_COMPANY_MAIN, Phone.TYPE_WORK_MOBILE -> "buildings-fill"; Phone.TYPE_HOME -> "house-fill"; Phone.TYPE_MOBILE -> "device-mobile"; else -> "phone-fill" }
    /** The number one is called at first. */
    private fun main(f: Fact, c: Card) = Act("Use as Default Number", "check", on = c.of(Phone.CONTENT_ITEM_TYPE).firstOrNull() !== f) { Desk.work.execute { context.contentResolver.update(android.content.ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, f.id), android.content.ContentValues().apply { put("is_super_primary", 1); put("is_primary", 1) }, null, null) } }
    /** With the mailbox here, or whatever else writes letters. */
    private fun mail(at: String) = Desk.work.execute { val own = dev.tenshell.mail.Letters.of(context).boxes().isNotEmpty(); post { if (own) pages.push(dev.tenshell.mail.WritePage(context, null, to = listOf(dev.tenshell.mail.Whose("", at)))) else start(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", at, null))) } }
    private fun start(i: Intent) { try { context.startActivity(i, Go.plain()) } catch (e: Exception) { pages.toast.say("No app for this") } }
    private fun text(n: String) = Desk.work.execute { val t = SmsTalk.to(context, listOf(n)); post { pages.push(TalkPage(context, t)) } }

    override fun acts(): List<Act> {
        val c = card ?: return emptyList(); val n = book.person(id)?.numbers?.filter { it.speaks }.orEmpty()
        fun number(go: (String) -> Unit) { if (n.size == 1) go(n[0].number) else pages.menu.open(Held(c.name, "", n.map { x -> Act("${x.kind}  ${People.nice(x.number)}", "phone") { go(x.number) } }), emptyList()) }
        return listOf(Act("Edit", "pencil-simple") { edit() }, Act(if (c.dear) "Remove Favorite" else "Add as Favorite", if (c.dear) "favourite-remove" else "favourite-add") { dear() }, Act("Links", "link") { links() },
            Act("Call", "phone", on = n.isNotEmpty()) { number { Dial.call(context, it) } }, Act("Send Text Message", "chat-circle-text", on = n.isNotEmpty()) { number(::text) },
            Act("Add to Group", "users") { groups() }, Act("Share Contact", "contact-share") { Cards.share(context, listOf(id)) },
            Act("Delete", "trash", "Del", last = true) { pages.dialog.ask("Delete", "Delete ${c.name}?", Act("Cancel") {}, Act("Delete") { card = null; pages.pop(); book.delete(listOf(id)) }) })
    }
    private fun groups() = Desk.work.execute {
        val l = Crowds.all(context)
        post { pages.menu.open(Held("Add to Group", name, l.map { g -> Act(g.name, if (id in g.members) "check" else "users", on = id !in g.members) { Desk.work.execute { Crowds.join(context, g.ids[0], id) } } } + Act("New Group", "plus") { pages.push(GroupEdit(context, null, listOf(id))) }), emptyList()) }
    }

    // ---- the picture and the two sides

    override fun bar(c: Canvas) {
        val h = BAR + photo.at; val bright = colors.bright; val k = card
        fill.color = colors.surface; c.drawRect(0f, 0f, W, top, fill)
        if (photo.at > 0f) {
            c.save(); c.clipRect(0f, 0f, W, h)
            val f = face
            if (f != null) Type.face(c, f, 0f, 0f, W, h) else Type.figure(c, 0f, (h - 720f) / 2 + 10f, 720f, bright, ground = if (bright) 0xFFD5D5D5.toInt() else 0xFF141414.toInt())
            if (at == On.HEAD && headAt == PHOTO) { fill.color = 0x80087099.toInt(); c.drawRect(0f, 0f, W, h, fill) }
            shade.shader = LinearGradient(0f, h - 228f, 0f, h, 0, 0xA8000000.toInt(), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W, h, shade)
            // The clock is read on it.
            shade.shader = LinearGradient(0f, 0f, 0f, 60f, 0x90000000.toInt(), 0, Shader.TileMode.CLAMP); c.drawRect(0f, 0f, W, 60f, shade)
            if (k != null) {
                val under = listOf(k.company, k.job).filter { it.isNotBlank() }
                var y = h - 25f - under.size * 30f - if (under.isEmpty()) 0f else 0f
                large.textSize = 38f; val wide = large.measureText(k.name); if (wide > 620f) large.textSize = (38f * 620f / wide).coerceAtLeast(26f)
                val t = Look.short(k.name, large, 620f); c.drawText(t, 0, t.length, 16f, y, large); y += 32f
                for (u in under) { val s = Look.short(u, less, 620f); c.drawText(s, 0, s.length, 16f, y, less); y += 30f }
                val lit = at == On.HEAD && headAt == STAR
                if (lit) { fill.color = Look.FOCUS; c.drawRect(660f, h - 59f, W, h, fill) }
                Look.icon(c, "star-fill", 690f, h - 30f, 29f, if (k.dear && !lit) Look.ACCENT else Color.WHITE)
            }
            c.restore()
        }
        fill.color = if (bright) 0xFFF6F6F6.toInt() else colors.surface; c.drawRect(0f, h, W, h + 88f, fill)
        fill.color = colors.bandRule; c.drawRect(0f, h + 88f, W, h + 90f, fill)
        fill.color = if (bright) 0xFFEFEFEF.toInt() else 0xFF282828.toInt(); c.drawRect(18f, h + 16f, 702f, h + 72f, fill)
        for ((n, w) in listOf("Details", "Activity").withIndex()) {
            val x = 18f + 342f * n; val lit = at == On.HEAD && headAt == SIDES + n; val on = n == tab
            if (lit || on || touched == n) { fill.color = if (lit) Look.FOCUS else if (on) (if (bright) -1 else Color.BLACK) else 0x4D0092CC; c.drawRect(x + 3f, h + 19f, x + 339f, h + 69f, fill) }
            seg.color = if (lit) Color.WHITE else if (on) Look.ACCENT else colors.text; c.drawText(w, x + 171f, h + 53f, seg)
        }
    }
    private var touched = -1
    private val large = Look.text(38f, Look.regular, Color.WHITE); private val less = Look.text(24f, Look.regular, Color.WHITE)
    private val seg = Look.text(28f, Look.semibold, 0, Paint.Align.CENTER); private val shade = Paint()

    private fun turn(n: Int) {
        if (n == tab) return
        tab = n; scroll.to(0f); light(null); list()
        photo.go(if (n == DETAILS) TALL else 0f, 250f)
    }
    private fun wide() { if (face != null) photo.go(if (photo.to > TALL) TALL else WIDE, 300f) }

    override fun tap(x: Float, y: Float) {
        val h = BAR + photo.at
        if (y >= top) super.tap(x, y) else if (y >= h) turn(if (x < W / 2) DETAILS else ACTIVITY) else if (x > 640f && y > h - 79f) dear() else wide()
    }
    override fun toHead() { at = On.HEAD; headAt = SIDES + tab; invalidate() }
    override fun key(code: Int, e: KeyEvent): Boolean {
        if (at == On.HEAD) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> if (headAt >= SIDES && photo.at > 0f) headAt = STAR
                KeyEvent.KEYCODE_DPAD_DOWN -> if (headAt < SIDES) headAt = SIDES + tab else return super.key(code, e)
                KeyEvent.KEYCODE_DPAD_LEFT -> headAt = if (headAt >= SIDES) SIDES else PHOTO
                KeyEvent.KEYCODE_DPAD_RIGHT -> headAt = if (headAt >= SIDES) SIDES + 1 else STAR
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (e.repeatCount == 0) { val h = headAt; when (h) { PHOTO -> wide(); STAR -> dear(); else -> { turn(h - SIDES); at = On.HEAD; headAt = h } } } }
                else -> return super.key(code, e)
            }
            invalidate(); return true
        }
        if (code == KeyEvent.KEYCODE_CALL) { if (e.repeatCount == 0) (litRow as? DetailRow)?.takeIf { it.key.startsWith("call") }?.open() ?: acts().firstOrNull { it.name == "Call" && it.on }?.run?.invoke(); return true }
        return super.key(code, e)
    }
    override fun back(): Boolean { if (photo.to > TALL) { photo.go(TALL, 300f); return true }; return super.back() }

    /** One thing that went between you. */
    private inner class ActivityRow(private val p: Past) : Row(p.key, (98f * Type.k).roundToInt().toFloat()) {
        override fun open() { if (p.kept != null) Desk.work.execute { val t = AppTalk(context, p.kept); post { if (t.mail) t.letter() else pages.push(TalkPage(context, t)) } } else if (p.number != null && p.text) this@CardPage.text(p.number) else pages.push(CallPage(context, this@CardPage.name, p.number.orEmpty())) }
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val k = Type.k
            if (p.glyph != null) Look.glyph(c, p.glyph, 48f, y + tall / 2, 56f, if (lit) Color.WHITE else p.ink) else Look.icon(c, p.icon, 48f, y + tall / 2, 44f, if (lit) Color.WHITE else p.ink)
            stamp.color = if (lit) 0xD0FFFFFF.toInt() else l.colors.second; val d = `when`(p.at); c.drawText(d, 704f, y + tall / 2 + 8f * k, stamp)
            Type.text.color = if (lit) Color.WHITE else l.colors.text; val s = Look.short(p.words, Type.text, 704f - 112f - 20f - stamp.measureText(d)); c.drawText(s, 0, s.length, 112f, y + tall / 2 + 10f * k, Type.text)
        }
    }
    private fun `when`(t: Long): String = if (DateUtils.isToday(t)) DateFormat.getTimeFormat(context).format(Date(t)) else DateFormat.format(DateFormat.getBestDateTimePattern(resources.configuration.locales[0], if (System.currentTimeMillis() - t < 300L * 86_400_000) "dMMM" else "dMMMyyyy"), t).toString()
    private val stamp = Look.words(24f, Look.light, 0, Paint.Align.RIGHT)

    private companion object { const val DETAILS = 0; const val ACTIVITY = 1; const val TALL = 150f; const val WIDE = 440f; const val PHOTO = 0; const val STAR = 1; const val SIDES = 2; const val GOLD = 0xFFF0C010.toInt() }
}

/** What went between you and someone: texts, calls, and what their apps told of. */
class Past(val key: String, val icon: String, val ink: Int, val words: String, val at: Long, val number: String? = null, val text: Boolean = false, val kept: Store.Kept? = null, val glyph: Bitmap? = null) {
    companion object {
        fun of(c: Context, card: Card): List<Past> {
            val numbers = card.of(Phone.CONTENT_ITEM_TYPE).map { it.value }; val out = ArrayList<Past>()
            fun has(n: String) = numbers.any { Book.same(it, n) }
            try { for (t in SmsTalk.all(c)) if (t.numbers.size == 1 && has(t.numbers[0])) for (l in SmsTalk.of(c, t.id).lines().takeLast(50)) out += Past("sms${l.id}", if (l.mine) "arrow-bend-up-right" else "chat-circle-text-fill", if (l.mine) 0xFF8A8A8A.toInt() else HubItems.GOLD, l.text.replace('\n', ' ').ifEmpty { "Picture" }, l.time, t.numbers[0], true) } catch (e: Exception) {}
            try { for (x in Calls.read(c)) if (x.number.isNotEmpty() && has(x.number)) { val (icon, words) = HubItems.kind(x.type); out += Past("call${x.id}", icon, if (x.missed) HubItems.RED else if (x.type == CallLog.Calls.OUTGOING_TYPE) Dial.GREEN else HubItems.BLUE, words, x.at, x.number) } } catch (e: Exception) {}
            try { for (t in Store.of(c).talks()) if (!t.many && t.name.equals(card.name, true)) for (l in Store.of(c).lines(t.id).takeLast(30)) out += Past("told${l.id}", if (t.mail) "envelope-fill" else "chats-fill", if (t.mail) HubItems.GOLD else HubItems.BLUE, l.text.replace('\n', ' ').ifEmpty { "Picture" }, l.time, kept = t, glyph = if (t.mail) null else Glyphs.of(c, t.app)) } catch (e: Exception) {}
            return out.sortedByDescending { it.at }.take(100)
        }
    }
}

/** A way to reach someone over what it is. */
class DetailRow(key: String, private val icon: String, private val ink: Int, override val name: String, override val about: String, private val glyph: Bitmap? = null, private val held: () -> List<Act> = { emptyList() }, private val go: () -> Unit) : Row(key, (87f * Type.k).roundToInt().toFloat()) {
    override fun open() = go()
    override fun acts() = held()
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val k = Type.k; val i = if (lit) Color.WHITE else if (ink != 0) ink else l.colors.text
        if (glyph != null) Look.glyph(c, glyph, 48f, y + tall / 2 - 2f, 60f, i) else Look.icon(c, icon, 48f, y + tall / 2 - 2f, 54f, i)
        Type.name.typeface = Look.regular; Type.name.color = if (lit) Color.WHITE else l.colors.text
        val s = Look.short(name, Type.name, 590f); c.drawText(s, 0, s.length, 112f, y + 36f * k, Type.name)
        sub.color = if (lit) 0xD0FFFFFF.toInt() else l.colors.second; val t = Look.short(about, sub, 590f); c.drawText(t, 0, t.length, 112f, y + 75f * k, sub)
    }
    companion object { val sub = Look.words(30f, Look.regular, 0) }
}
/** The grey between one kind and the next. */
class Between(key: String) : Row(key, 16f) {
    override val lights get() = false
    override val stays get() = false
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) { l.paint.color = if (l.colors.bright) 0xFFD6D6D6.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(0f, y, 720f, y + tall, l.paint) }
}
/** An address on its lines. */
class PlaceRow(key: String, override val name: String, private val place: String, private val held: () -> List<Act>, private val lines: List<String> = place.split('\n').filter { it.isNotBlank() }, private val go: () -> Unit) : Row(key, ((64f + 40f * lines.size + 24f) * Type.k).roundToInt().toFloat()) {
    override val about get() = lines.joinToString(", ")
    override fun open() = go()
    override fun acts() = held()
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val k = Type.k; Look.icon(c, "map-pin-fill", 52f, y + 50f, 52f, if (lit) Color.WHITE else 0xFF17B817.toInt())
        Type.name.typeface = Look.regular; Type.name.color = if (lit) Color.WHITE else l.colors.text; c.drawText(name, 102f, y + 57f * k, Type.name)
        DetailRow.sub.color = if (lit) 0xD0FFFFFF.toInt() else l.colors.second
        for ((n, s) in lines.withIndex()) { val t = Look.short(s, DetailRow.sub, 600f); c.drawText(t, 0, t.length, 102f, y + (97f + 40f * n) * k, DetailRow.sub) }
    }
}
/** Words that run on. */
class NoteRow(key: String, override val name: String, private val words: String, private val laid: StaticLayout = StaticLayout.Builder.obtain(words, 0, words.length, ink, 688).setIncludePad(false).build(), private val held: () -> List<Act>) : Row(key, 64f * Type.k + laid.height + 14f) {
    override val about get() = words
    override fun acts() = held()
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val i = if (lit) Color.WHITE else l.colors.text; ink.color = i
        c.drawText(name, 16f, y + 45f * Type.k, ink); c.save(); c.translate(16f, y + 60f * Type.k); laid.draw(c); c.restore()
    }
    private companion object { val ink = Look.words(30f, Look.regular, 0) }
}

/** The parts of someone from several places: taken apart, or one more put to them. */
class LinksPage(context: Context, private val id: Long) : ListPage(context) {
    override val name = "Links"
    override val searches get() = false
    private var raws = listOf<Raw>()
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; main = Act("Add Link", "link-add") { add() } } }
    override fun came() = load()
    private fun load(): Unit = Desk.work.execute {
        val l = Card.raws(context, id)
        val out = l.map { r -> val who = context.contentResolver.query(android.content.ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, r.id), arrayOf("display_name"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }.orEmpty()
            LinkRow(r, who, Accounts.label(context, r.type, r.account)) { if (l.size < 2) emptyList() else listOf(Act("Unlink", "scissors") { Desk.work.execute { Card.join(context, listOf(r), l - r, false); post { load() } } }) } }
        post { raws = l; show(out) }
    }
    private fun add() = pages.push(ChoosePage(context, "Link Contacts", { it.id != id }) { p -> Desk.work.execute { Card.join(context, raws, Card.raws(context, p.id), true); post { load() } } })
    private class LinkRow(r: Raw, override val name: String, override val about: String, private val held: () -> List<Act>) : Row("raw${r.id}", (88f * Type.k).roundToInt().toFloat()) {
        override fun acts() = held()
        override val cells = held().map { a -> Act(a.name, a.icon) { a.run() } }
        override fun cellAt(x: Float) = if (x > 600f) cells.firstOrNull() else null
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val k = Type.k; Look.icon(c, "address-book", 48f, y + tall / 2 - 1f, 48f, if (lit) Color.WHITE else l.colors.text)
            Type.name.typeface = Look.regular; Type.name.color = if (lit) Color.WHITE else l.colors.text; val s = Look.short(name, Type.name, 480f); c.drawText(s, 0, s.length, 97f, y + 39f * k, Type.name)
            Type.text.color = if (lit) 0xD0FFFFFF.toInt() else l.colors.second; c.drawText(about, 97f, y + 74f * k, Type.text)
            for (a in cells) { val on = l.lights(a) || l.pressedCell === a; if (on) { l.paint.color = Look.FOCUS; c.drawRect(600f, y, 720f, y + tall - 2f, l.paint) }; Look.icon(c, a.icon, 660f, y + 34f, 40f, if (on || lit) Color.WHITE else Look.ACCENT); Type.small.color = if (on || lit) Color.WHITE else l.colors.second; c.drawText(a.name, 660f, y + tall - 14f, Type.small) }
        }
    }
}
