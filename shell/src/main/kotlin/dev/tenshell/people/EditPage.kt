package dev.tenshell.people

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Im
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.text.InputType
import android.view.inputmethod.EditorInfo
import dev.tenshell.hub.Attaches
import dev.tenshell.hub.People
import dev.tenshell.kit.Act
import dev.tenshell.kit.Button
import dev.tenshell.kit.Day
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Field
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.Gap
import dev.tenshell.kit.Held
import dev.tenshell.kit.Line
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Part
import dev.tenshell.kit.Row
import dev.tenshell.kit.Rule
import dev.tenshell.kit.Stop
import dev.tenshell.kit.Type
import dev.tenshell.kit.Words
import dev.tenshell.ui.Look
import java.time.LocalDate

/** What a new contact starts with. */
class Given(val name: String = "", val company: String = "", val job: String = "", val numbers: List<Pair<String, Int>> = emptyList(), val mails: List<Pair<String, Int>> = emptyList(), val place: String = "", val note: String = "", val web: String = "", val days: List<Pair<LocalDate, Int>> = emptyList(), val picture: Bitmap? = null) {
    val first get() = name.trim().substringBeforeLast(' ', name.trim()); val last get() = name.trim().substringAfterLast(' ', "")
}

/** BB10's sheet for a contact: new, or one there is. */
class EditPage(context: Context, private val id: Long?, private val given: Given = Given(), private val done: (Long) -> Unit = {}) : FormPage(context) {
    override val name get() = if (id == null) "New Contact" else "Edit Contact"
    private var card: Card? = null
    private var up = false
    private var places = listOf(Accounts.Place(null, null, "Local Contacts")); private var place = 0
    private var before = ""
    override val ready get() = up && if (id == null) first.text.isNotBlank() || last.text.isNotBlank() || company.text.isNotBlank() || slots.any { it.value.isNotEmpty() } else changed
    override val changed get() = up && now() != before

    /** One value: a line or a day, and what it is of. */
    private inner class Slot(val sort: Sort, val fact: Fact?, val part: Part, val kinds: List<Pair<String, Int>>, val own: String?) {
        val line get() = part as? Line
        val type get() = line?.let { kinds.getOrNull(it.kind)?.second } ?: if (part is Day) kinds[0].second else 0
        val value: String get() = when (part) { is Day -> part.date.toString(); is Line -> (listOf(part.field) + (extra ?: emptyList())).joinToString("\n") { it.text.toString().trim() }.let { if (it.isBlank()) "" else it }; else -> "" }
        var extra: List<Field>? = null
    }
    private enum class Sort(val words: String, val mime: String) {
        NAME("", StructuredName.CONTENT_ITEM_TYPE), JOB("Company Details", Organization.CONTENT_ITEM_TYPE), PHONE("Phone Number", Phone.CONTENT_ITEM_TYPE), MAIL("Email Address", Email.CONTENT_ITEM_TYPE),
        CHAT("Instant Messaging", Im.CONTENT_ITEM_TYPE), PLACE("Address", StructuredPostal.CONTENT_ITEM_TYPE), DAY("Date", Event.CONTENT_ITEM_TYPE), WEB("Website", Website.CONTENT_ITEM_TYPE), NOTE("Notes", Note.CONTENT_ITEM_TYPE)
    }
    private val slots = ArrayList<Slot>()
    private val first = field("First Name", InputType.TYPE_TEXT_FLAG_CAP_WORDS); private val last = field("Last Name", InputType.TYPE_TEXT_FLAG_CAP_WORDS); private val company = field("Company Name", InputType.TYPE_TEXT_FLAG_CAP_WORDS)
    private var ring: String? = null
    private var photo: Bitmap? = null; private var newPhoto = false; private var noPhoto = false

    init { foot.set { middle = Act("Add Field", "textbox") { fields() }; dots = true; onDots = { pages.menu() } } }

    private fun field(hint: String, kind: Int, base: Int = InputType.TYPE_CLASS_TEXT) = Field(context, hint, 32.1f) { if (up) { redo() } }.apply { inputType = base or kind; imeOptions = imeOptions or EditorInfo.IME_ACTION_NEXT }
    /** A line that was empty has its cross now, or none any more. */
    private var marks = 0
    private fun redo() { val n = slots.count { it.line?.written == true }; if (n != marks) { marks = n; arrange() }; invalidate() }

    override fun came() {
        if (up) return
        if (id == null) { photo = given.picture; newPhoto = photo != null; fill(null); Desk.work.execute { val l = Accounts.all(context); val at = context.getSharedPreferences("people", 0).getString("place", null)?.let { k -> l.indexOfFirst { it.name + "|" + it.type == k } } ?: -1; post { places = l; if (at >= 0) place = at; lay() } } }
        else Desk.work.execute { val c = Card.read(context, id); val f = c?.picture?.let { People.face(context, it) }; post { if (c == null) pages.pop() else { photo = f; fill(c) } } }
    }

    private fun fill(c: Card?) {
        card = c; ring = c?.ring
        val names = c?.facts?.firstOrNull { it.mime == StructuredName.CONTENT_ITEM_TYPE }
        first.fill(if (c == null) given.first else names?.v?.get(2) ?: if (names?.v?.get(3) == null) c.name else ""); last.fill(if (c == null) given.last else names?.v?.get(3).orEmpty())
        val work = c?.facts?.firstOrNull { it.mime == Organization.CONTENT_ITEM_TYPE }
        company.fill(if (c == null) given.company else work?.v?.get(1).orEmpty())
        for ((n, k) in NAMES.withIndex()) (if (k.second == NICK) c?.facts?.firstOrNull { it.mime == Nickname.CONTENT_ITEM_TYPE }?.v?.get(1) else names?.v?.get(k.second))?.takeIf { it.isNotBlank() }?.let { add(Sort.NAME, null, it, n) }
        for ((n, k) in JOBS.withIndex()) (if (c == null) if (n == 0) given.job else null else work?.v?.get(k.second))?.takeIf { it.isNotBlank() }?.let { add(Sort.JOB, null, it, n) }
        if (c != null) for (s in listOf(Sort.PHONE, Sort.MAIL, Sort.CHAT, Sort.PLACE, Sort.DAY, Sort.WEB, Sort.NOTE)) for (f in c.facts.filter { it.mime == s.mime }) {
            if (s == Sort.PLACE) add(s, f, "", type = f.v[2]?.toIntOrNull(), own = f.v[3], more = PLACE.map { f.v[it].orEmpty() }.let { l -> if (l.all(String::isEmpty)) listOf(f.value) + List(l.size - 1) { "" } else l })
            else if (f.value.isNotBlank()) add(s, f, f.value, type = (if (s == Sort.CHAT) f.v[5] else f.v[2])?.toIntOrNull(), own = if (s == Sort.CHAT) f.v[6] else f.v[3])
        }
        before = if (c == null) "" else { up = true; now() }
        for ((n, t) in given.numbers) if (slots.none { it.sort == Sort.PHONE && Book.same(it.value, n) }) add(Sort.PHONE, null, n, type = if (c == null) t else free(Sort.PHONE))
        for ((n, t) in given.mails) if (slots.none { it.sort == Sort.MAIL && it.value == n }) add(Sort.MAIL, null, n, type = t)
        if (given.place.isNotBlank()) add(Sort.PLACE, null, "", more = listOf(given.place, "", "", "", "", ""))
        if (given.web.isNotBlank()) add(Sort.WEB, null, given.web)
        if (given.note.isNotBlank()) add(Sort.NOTE, null, given.note)
        for ((d, t) in given.days) add(Sort.DAY, null, d.toString(), type = t)
        for (s in listOf(Sort.PHONE, Sort.MAIL, Sort.PLACE)) if (slots.none { it.sort == s }) add(s, null, "")
        up = true; marks = slots.count { it.line?.written == true }; lay()
        if (id == null) { before = if (given.numbers.isEmpty() && given.mails.isEmpty()) now() else ""; if (given.name.isEmpty() || given.numbers.isNotEmpty()) stand(first) }
    }

    private fun kinds(s: Sort): List<Pair<String, Int>> = when (s) {
        Sort.NAME -> NAMES; Sort.JOB -> JOBS
        Sort.PHONE -> listOf("Mobile" to Phone.TYPE_MOBILE, "Work" to Phone.TYPE_WORK, "Home" to Phone.TYPE_HOME, "Main" to Phone.TYPE_MAIN, "Work Fax" to Phone.TYPE_FAX_WORK, "Home Fax" to Phone.TYPE_FAX_HOME, "Pager" to Phone.TYPE_PAGER, "Other" to Phone.TYPE_OTHER)
        Sort.MAIL -> listOf("Personal" to Email.TYPE_HOME, "Work" to Email.TYPE_WORK, "Other" to Email.TYPE_OTHER)
        Sort.CHAT -> listOf("Jabber" to Im.PROTOCOL_JABBER, "Skype" to Im.PROTOCOL_SKYPE, "QQ" to Im.PROTOCOL_QQ, "ICQ" to Im.PROTOCOL_ICQ, "AIM" to Im.PROTOCOL_AIM)
        Sort.PLACE -> listOf("Home" to StructuredPostal.TYPE_HOME, "Work" to StructuredPostal.TYPE_WORK, "Other" to StructuredPostal.TYPE_OTHER)
        Sort.WEB -> listOf("Other" to Website.TYPE_OTHER, "Personal" to Website.TYPE_HOME, "Work" to Website.TYPE_WORK, "Blog" to Website.TYPE_BLOG)
        else -> emptyList()
    }
    private fun free(s: Sort): Int = kinds(s).firstOrNull { k -> slots.none { it.sort == s && it.value.isNotEmpty() && it.type == k.second } }?.second ?: kinds(s).last().second

    private fun add(s: Sort, fact: Fact?, value: String, at: Int? = null, type: Int? = null, own: String? = null, more: List<String>? = null): Slot {
        if (s == Sort.DAY) {
            val t = type ?: Event.TYPE_BIRTHDAY; val words = fact?.kind?.ifEmpty { null } ?: if (t == Event.TYPE_ANNIVERSARY) "Anniversary" else "Birthday"
            return Slot(s, fact, Day(words, Card.day(value)) { gone(it) }, listOf(words to t), own).also { slots += it }
        }
        // A kind of one's own keeps its name.
        val listed = kinds(s); val k = if (at == null && type != null && listed.none { it.second == type }) listed + ((fact?.kind?.ifEmpty { null } ?: own ?: "Other") to type) else listed
        val n = at ?: k.indexOfFirst { it.second == (type ?: if (value.isEmpty() && more == null) free(s) else k[0].second) }.coerceAtLeast(0)
        val f = when (s) {
            Sort.PHONE -> field("Phone Number", 0, InputType.TYPE_CLASS_PHONE)
            Sort.MAIL -> field("Email Address", InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS); Sort.WEB -> field("Website", InputType.TYPE_TEXT_VARIATION_URI)
            Sort.NAME -> field("Name Detail", InputType.TYPE_TEXT_FLAG_CAP_WORDS); Sort.JOB -> field("Company Details", InputType.TYPE_TEXT_FLAG_CAP_WORDS)
            Sort.CHAT -> field("Instant Messaging", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); Sort.PLACE -> field("Street Address", InputType.TYPE_TEXT_FLAG_CAP_WORDS)
            else -> field("Enter text", InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE).apply { maxLines = 3 }
        }
        val rest = if (s == Sort.PLACE) listOf("PO Box/Apt/Suite", "City", "State/Prov/Region", "Zip/Postal Code", "Country").map { field(it, InputType.TYPE_TEXT_FLAG_CAP_WORDS) } else emptyList()
        if (more != null) { f.fill(more[0].replace('\n', ' ')); rest.forEachIndexed { i, r -> r.fill(more[i + 1]) } } else f.fill(value)
        return Slot(s, fact, Line(f, k.map { it.first }, n, rest, if (s == Sort.NAME) 20f else 0f, if (s == Sort.NOTE) 100f else 56f, ::gone) { invalidate() }, k, own).also { it.extra = rest.ifEmpty { null }; slots += it }
    }

    private fun gone(p: Part) {
        val s = slots.first { it.part === p }; val same = slots.filter { it.sort == s.sort }; val n = same.indexOf(s); slots -= s
        if (same.size == 1 && (s.sort == Sort.PHONE || s.sort == Sort.MAIL || s.sort == Sort.PLACE)) add(s.sort, null, "")
        marks = slots.count { it.line?.written == true }; lay()
        slots.filter { it.sort == s.sort }.let { it.getOrNull(n.coerceAtMost(it.size - 1)) }?.let { stand(it.line?.field ?: it.part) }
    }

    /** All of it in BB10's order. */
    private fun lay() {
        parts.clear()
        if (id == null) { parts += Gap(20f); parts += Button("Save to: ${places[place].label}", "address-book", left = true) { where() }; parts += Gap(28f) }
        parts += Face()
        parts += Gap(8f); parts += Line(first, gap = 20f); parts += Line(last, gap = 20f)
        section(Sort.NAME); parts += Rule(); parts += Words("Company Name"); parts += Line(company)
        section(Sort.JOB); section(Sort.PHONE); section(Sort.MAIL); section(Sort.CHAT); section(Sort.PLACE); section(Sort.DAY); section(Sort.WEB); section(Sort.NOTE)
        parts += Gap(18f); parts += Rule(); parts += Gap(10f); parts += Button("Ring Tone" + (toneName()?.let { ": $it" } ?: "")) { tone() }; parts += Gap(20f)
        arrange()
    }
    private fun section(s: Sort) {
        val l = slots.filter { it.sort == s }; if (l.isEmpty()) return
        if (s.words.isNotEmpty()) parts += Words(s.words)
        l.forEachIndexed { n, x -> if (n > 0 && s != Sort.NAME && s != Sort.DAY) parts += Gap(8f); parts += x.part }
    }

    // ---- what can be added

    private fun fields() = pages.push(FieldsPage(context) { word ->
        val s = when (word) { "Name Details" -> Sort.NAME; "Company Details" -> Sort.JOB; "Phone Number", "Fax", "Pager" -> Sort.PHONE; "Email Address" -> Sort.MAIL; "Instant Messaging" -> Sort.CHAT; "Postal Address" -> Sort.PLACE; "Website" -> Sort.WEB; "Notes" -> Sort.NOTE; else -> Sort.DAY }
        val t = when (word) { "Fax" -> Phone.TYPE_FAX_WORK; "Pager" -> Phone.TYPE_PAGER; "Birthday" -> Event.TYPE_BIRTHDAY; "Anniversary" -> Event.TYPE_ANNIVERSARY; else -> null }
        val x = slots.firstOrNull { it.sort == s && it.value.isEmpty() && t == null } ?: add(s, null, if (s == Sort.DAY) LocalDate.now().toString() else "", type = t)
        lay(); postDelayed({ stand(x.line?.field ?: x.part) }, 280)
    })
    override fun acts() = listOf(Act("Add Field", "textbox") { fields() }, Act("Save", "floppy-disk", on = ready) { save() }, Act("Cancel", "prohibit") { cancel() })
    private fun where() = pages.menu.open(Held("Save to", "", places.mapIndexed { n, p -> Act(p.label, if (n == place) "check" else "address-book") { place = n; lay() } }), emptyList())
    override fun shut(): Boolean { val o = parts.firstOrNull { it is Line && it.open || it is Day && it.open } ?: return false; (o as? Line)?.close(); (o as? Day)?.close(); return true }

    // ---- their ring tone

    private fun toneName(): String? = ring?.let { r -> if (r.isEmpty()) "None" else try { android.media.RingtoneManager.getRingtone(context, Uri.parse(r))?.getTitle(context) } catch (e: Exception) { null } }
    private fun tone() {
        val i = Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_RINGTONE).putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, ring?.let(Uri::parse) ?: android.provider.Settings.System.DEFAULT_RINGTONE_URI)
        (context as? Asks)?.ask(i) { r -> val u = r.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java); ring = if (u == null) "" else if (u == android.provider.Settings.System.DEFAULT_RINGTONE_URI) null else u.toString(); lay() }
    }

    // ---- their picture

    private inner class Face : Part() {
        override val tall = 200f
        override val stops = listOf(Stop(0f, 720f, 0f, 200f, key = this) { press() })
        private fun press() { if (photo == null) take() else pages.menu.open(Held("Contact Picture", "", listOf(Act("Change Picture", "image") { take() }, Act("Remove Picture", "trash", last = true) { photo = null; newPhoto = false; noPhoto = true; invalidate() })), emptyList()) }
        override fun draw(c: Canvas, y: Float) {
            val p = paint; val bright = colors.bright; val lit = lights(this)
            p.color = if (lit) Look.FOCUS else if (bright) 0xFFE6E6E6.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(0f, y, 720f, y + 200f, p)
            photo?.let { Type.face(c, it, 260f, y, 200f) } ?: run {
                p.color = if (lit) Color.WHITE else 0xFF8C8C8C.toInt(); c.drawRect(300f, y + 94f, 420f, y + 99f, p); c.drawRect(357f, y + 36f, 362f, y + 156f, p)
                add.color = if (lit) Color.WHITE else colors.text; c.drawText("Add contact picture", 360f, y + 185f, add)
            }
            if (presses(this)) { p.color = press; c.drawRect(0f, y, 720f, y + 200f, p) }
        }
        private val add = Look.text(28f, Look.regular, 0, android.graphics.Paint.Align.CENTER)
    }
    private fun take() = (context as? Attaches)?.pick { u -> Desk.work.execute {
        val b = try { android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(context.contentResolver, u)) { d, i, _ -> val s = minOf(i.size.width, i.size.height); d.isMutableRequired = false; d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE; if (s > 1440) d.setTargetSampleSize(s / 720) } } catch (e: Exception) { null }
        val s = b?.let { minOf(it.width, it.height) } ?: 0
        val f = b?.let { Bitmap.createScaledBitmap(Bitmap.createBitmap(it, (it.width - s) / 2, (it.height - s) / 2, s, s), minOf(s, 720), minOf(s, 720), true) }
        post { if (f != null) { photo = f; newPhoto = true; noPhoto = false; invalidate() } else pages.toast.say("Can't open this picture") }
    } } ?: Unit

    // ---- kept

    private fun now() = listOf(first.text, last.text, company.text, ring, newPhoto, noPhoto).joinToString("\u0001") + slots.filter { it.value.isNotEmpty() }.joinToString("\u0001") { "${it.sort}${it.type}${it.value}" }

    override fun save() {
        if (!ready) return
        val c = card; val values = slots.map { Kept(it.sort, it.fact, it.type, it.own, it.kinds.getOrNull(it.line?.kind ?: 0)?.first.orEmpty(), it.value, it.extra != null) }
        val f = first.text.toString().trim(); val l = last.text.toString().trim(); val w = company.text.toString().trim(); val face = photo.takeIf { newPhoto }; val none = noPhoto; val tone = ring; val at = places[place]
        up = false; pages.hideKeys()
        Desk.work.execute {
            val r = try { write(c, at, f, l, w, values, face, none, tone) } catch (e: Exception) { android.util.Log.w("tenshell", "contact", e); null }
            post { if (r == null) { up = true; pages.toast.say("Not saved") } else { if (id == null) context.getSharedPreferences("people", 0).edit().putString("place", at.name + "|" + at.type).apply(); pages.pop(); done(r) } }
        }
    }
    private class Kept(val sort: Sort, val fact: Fact?, val type: Int, val own: String?, val kind: String, val value: String, val lines: Boolean)

    private fun write(c: Card?, at: Accounts.Place, first: String, last: String, company: String, all: List<Kept>, face: Bitmap?, none: Boolean, tone: String?): Long {
        val r = context.contentResolver; val ops = ArrayList<ContentProviderOperation>()
        val raw = c?.raws?.firstOrNull { Accounts.writes(context, it) }
        if (raw == null) ops += ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI).withValue("account_name", at.name).withValue("account_type", at.type).build()
        fun put(mime: String, fact: Fact?, v: Map<String, Any?>) {
            if (fact != null) ops += ContentProviderOperation.newUpdate(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, fact.id)).withValues(values(v)).build()
            else if (v.values.any { it is String && it.isNotEmpty() }) ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).apply { if (raw == null) withValueBackReference("raw_contact_id", 0) else withValue("raw_contact_id", raw.id) }.withValue("mimetype", mime).withValues(values(v)).build()
        }
        fun of(s: Sort, column: Int, from: List<Pair<String, Int>>) = all.firstOrNull { it.sort == s && it.value.isNotEmpty() && from.any { k -> k.first == it.kind && k.second == column } }?.value
        val mine = c?.facts?.filter { x -> raw == null || x.raw == raw.id }.orEmpty()
        put(StructuredName.CONTENT_ITEM_TYPE, mine.firstOrNull { it.mime == StructuredName.CONTENT_ITEM_TYPE }.takeIf { raw != null }, mapOf("data1" to null, "data2" to first.ifEmpty { null }, "data3" to last.ifEmpty { null }) + NAMES.filter { it.second != NICK }.associate { "data${it.second}" to of(Sort.NAME, it.second, NAMES) })
        fun single(mime: String, v: Map<String, Any?>) { val f = c?.facts?.firstOrNull { it.mime == mime }; if (v.values.all { it == null }) { if (f != null) ops += ContentProviderOperation.newDelete(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, f.id)).build() } else put(mime, f, v) }
        single(Nickname.CONTENT_ITEM_TYPE, mapOf("data1" to of(Sort.NAME, NICK, NAMES)))
        single(Organization.CONTENT_ITEM_TYPE, mapOf("data1" to company.ifEmpty { null }) + JOBS.associate { "data${it.second}" to of(Sort.JOB, it.second, JOBS) })
        val rest = all.filter { it.sort != Sort.NAME && it.sort != Sort.JOB }; val left = rest.filter { it.value.isNotEmpty() }.mapNotNull { it.fact?.id }.toSet()
        for (f in c?.facts.orEmpty()) if (Sort.entries.any { it.mime == f.mime && it != Sort.NAME && it != Sort.JOB } && f.value.isNotBlank() && f.id !in left) ops += ContentProviderOperation.newDelete(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, f.id)).build()
        for (k in rest) {
            if (k.value.isEmpty()) continue
            val v: Map<String, Any?> = when (k.sort) {
                Sort.CHAT -> mapOf("data1" to k.value, "data5" to "${k.type}", "data6" to k.own)
                Sort.NOTE -> mapOf("data1" to k.value)
                Sort.DAY -> mapOf("data1" to k.value, "data2" to "${k.type}", "data3" to k.own)
                Sort.PLACE -> k.value.split('\n').let { l -> PLACE.withIndex().associate { (n, d) -> "data$d" to l.getOrNull(n)?.ifEmpty { null } } + mapOf("data1" to null, "data2" to "${k.type}", "data3" to k.own) }
                else -> mapOf("data1" to k.value, "data2" to "${k.type}", "data3" to k.own.takeIf { k.type == 0 })
            }
            // A day without its year stays so while nobody turned it.
            if (k.sort == Sort.DAY && k.fact != null && Card.day(k.fact.value).toString() == k.value) continue
            if (k.fact != null && k.sort != Sort.PLACE && v.all { (n, x) -> x == k.fact.v[n.drop(4).toInt()] }) continue
            put(k.sort.mime, k.fact, v)
        }
        if (none) for (f in c?.facts.orEmpty()) if (f.mime == Photo.CONTENT_ITEM_TYPE) ops += ContentProviderOperation.newDelete(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, f.id)).build()
        val got = r.applyBatch(ContactsContract.AUTHORITY, ops); val to = raw?.id ?: ContentUris.parseId(got[0].uri!!)
        if (raw == null && c != null) Card.join(context, listOf(Raw(to, null, null)), c.raws, true)
        if (face != null) r.openAssetFileDescriptor(Uri.withAppendedPath(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, to), ContactsContract.RawContacts.DisplayPhoto.CONTENT_DIRECTORY), "rw")!!.use { a -> a.createOutputStream().use { face.compress(Bitmap.CompressFormat.JPEG, 92, it) } }
        val person = r.query(ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, to), arrayOf("contact_id"), null, null, null)!!.use { it.moveToFirst(); it.getLong(0) }
        if (tone != c?.ring) r.update(Book.uri(person), ContentValues().apply { put("custom_ringtone", tone) }, null, null)
        return person
    }
    private fun values(m: Map<String, Any?>) = ContentValues().apply { for ((k, v) in m) if (v == null) putNull(k) else put(k, v.toString()) }

    private companion object {
        const val NICK = -1
        val NAMES = listOf("Prefix" to 4, "Middle Name" to 5, "Suffix" to 6, "Nickname" to NICK)
        val JOBS = listOf("Job Title" to 4, "Department" to 5)
        /** Street, box, city, region, code, country. */
        val PLACE = listOf(4, 5, 7, 8, 9, 10)
    }
}

/** An activity that asks another app for something. */
interface Asks { fun ask(i: Intent, got: (Intent) -> Unit) }

/** What else can be written of someone. */
class FieldsPage(context: Context, private val got: (String) -> Unit) : ListPage(context) {
    override val name = "Add Field"
    override val searches get() = false
    override val foots get() = H
    init { foot.visibility = GONE }
    override fun came() = show(listOf("Name Details", "Company Details", "Phone Number", "Fax", "Pager", "Email Address", "Instant Messaging", "Postal Address", "Birthday", "Anniversary", "Website", "Notes").map { OneRow(it) { pages.pop(); got(it) } })
    override fun bar(c: Canvas) {
        head(c); val lit = at == On.HEAD
        if (lit) { fill.color = Look.FOCUS; c.drawRect(0f, BAR, 120f, 116f, fill) }
        side.color = if (lit) Color.WHITE else Look.ACCENT; c.drawText("Cancel", 60f, 90f, side); fill.color = colors.bandRule; c.drawRect(119f, 52f, 120f, 105f, fill)
        big.color = colors.text; big.typeface = Look.semibold; big.textAlign = android.graphics.Paint.Align.CENTER; c.drawText(name, 360f, 94f, big)
    }
    private val side = Look.text(28f, Look.semibold, 0, android.graphics.Paint.Align.CENTER)
    override fun tap(x: Float, y: Float) { if (y in BAR..TOP) { if (x < 120f) pages.back() } else super.tap(x, y) }
    override fun toHead() { at = On.HEAD; invalidate() }
    override fun unfold() { pages.back() }
}
class OneRow(override val name: String, private val go: () -> Unit) : Row("one$name", 80f) {
    override fun open() = go()
    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) { ink.color = if (lit) Color.WHITE else l.colors.text; c.drawText(name, 16f, y + 50f, ink) }
    private companion object { val ink = Look.text(32f, Look.regular, 0) }
}
