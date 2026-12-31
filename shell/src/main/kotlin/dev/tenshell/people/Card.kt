package dev.tenshell.people

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Im
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** One thing kept about someone: [v] are data1 to data15, from 1. */
class Fact(val id: Long, val raw: Long, val mime: String, val v: Array<String?>, val kind: String = "") { val value get() = v[1].orEmpty() }
/** One account's part of someone. */
class Raw(val id: Long, val account: String?, val type: String?)

/** Everything kept about one person. Not read on the main thread. */
class Card(val id: Long, val key: String, val name: String, val dear: Boolean, val picture: Uri?, val ring: String?, val raws: List<Raw>, val facts: List<Fact>) {
    fun of(mime: String) = facts.filter { it.mime == mime && it.value.isNotBlank() }
    val company get() = facts.firstOrNull { it.mime == Organization.CONTENT_ITEM_TYPE }?.v?.get(1).orEmpty()
    val job get() = facts.firstOrNull { it.mime == Organization.CONTENT_ITEM_TYPE }?.v?.get(4).orEmpty()

    companion object {
        fun read(c: Context, id: Long): Card? {
            val head = c.contentResolver.query(Book.uri(id), arrayOf("lookup", "display_name", "starred", "photo_uri", "custom_ringtone"), null, null, null)?.use { if (it.moveToFirst()) Array(5) { n -> it.getString(n) } else null } ?: return null
            val raws = ArrayList<Raw>()
            c.contentResolver.query(ContactsContract.RawContacts.CONTENT_URI, arrayOf("_id", "account_name", "account_type"), "contact_id=$id AND deleted=0", null, "_id")?.use { while (it.moveToNext()) raws += Raw(it.getLong(0), it.getString(1), it.getString(2)) }
            val facts = ArrayList<Fact>()
            c.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf("_id", "raw_contact_id", "mimetype") + Array(14) { "data${it + 1}" }, "contact_id=$id", null, "is_super_primary DESC, raw_contact_id, _id")?.use {
                while (it.moveToNext()) {
                    val mime = it.getString(2); val v = arrayOfNulls<String>(16)
                    for (n in 1..14) v[n] = if (it.getType(n + 2) == android.database.Cursor.FIELD_TYPE_BLOB) null else it.getString(n + 2)
                    facts += Fact(it.getLong(0), it.getLong(1), mime, v, kind(c, mime, v))
                }
            }
            return Card(id, head[0].orEmpty(), head[1].orEmpty(), head[2] == "1", head[3]?.let(Uri::parse), head[4], raws, facts)
        }
        private fun kind(c: Context, mime: String, v: Array<String?>): String {
            val t = v[2]?.toIntOrNull() ?: 0; val r = c.resources
            return when (mime) {
                Phone.CONTENT_ITEM_TYPE -> Phone.getTypeLabel(r, t, v[3]).toString()
                Email.CONTENT_ITEM_TYPE -> Email.getTypeLabel(r, t, v[3]).toString()
                StructuredPostal.CONTENT_ITEM_TYPE -> StructuredPostal.getTypeLabel(r, t, v[3]).toString()
                Event.CONTENT_ITEM_TYPE -> if (t == Event.TYPE_CUSTOM) v[3].orEmpty().ifEmpty { "Date" } else c.getString(Event.getTypeResource(t))
                Website.CONTENT_ITEM_TYPE -> when (t) { Website.TYPE_WORK -> "Work"; Website.TYPE_HOME -> "Personal"; Website.TYPE_BLOG -> "Blog"; Website.TYPE_CUSTOM -> v[3].orEmpty().ifEmpty { "Website" }; else -> "Website" }
                Im.CONTENT_ITEM_TYPE -> v[6]?.takeIf { v[5] == "-1" && it.isNotBlank() } ?: Im.getProtocolLabel(r, v[5]?.toIntOrNull() ?: 0, v[6]).toString()
                else -> ""
            }
        }
        /** As it is kept: a day, or one without its year. */
        fun day(s: String): LocalDate? = try { LocalDate.parse(if (s.startsWith("--")) "2000" + s.drop(1) else s.take(10)) } catch (e: Exception) { null }
        fun shown(s: String): String { val d = day(s) ?: return s; return if (s.startsWith("--")) d.format(DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "dMMMM"))) else d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)) }

        /** This contact and [other] are one person, or are not. */
        fun join(c: Context, a: List<Raw>, b: List<Raw>, one: Boolean) {
            val ops = ArrayList<ContentProviderOperation>()
            for (x in a) for (y in b) ops += ContentProviderOperation.newUpdate(ContactsContract.AggregationExceptions.CONTENT_URI).withValue("type", if (one) ContactsContract.AggregationExceptions.TYPE_KEEP_TOGETHER else ContactsContract.AggregationExceptions.TYPE_KEEP_SEPARATE).withValue("raw_contact_id1", x.id).withValue("raw_contact_id2", y.id).build()
            c.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
        }
        fun raws(c: Context, id: Long): List<Raw> = c.contentResolver.query(ContactsContract.RawContacts.CONTENT_URI, arrayOf("_id", "account_name", "account_type"), "contact_id=$id AND deleted=0", null, "_id")?.use { q -> buildList { while (q.moveToNext()) add(Raw(q.getLong(0), q.getString(1), q.getString(2))) } } ?: emptyList()

        /** Several as one file, for whoever takes it. */
        fun files(c: Context, ids: List<Long>): Uri? {
            val keys = ids.mapNotNull { c.contentResolver.query(Book.uri(it), arrayOf("lookup"), null, null, null)?.use { q -> if (q.moveToFirst()) q.getString(0) else null } }
            return if (keys.isEmpty()) null else if (keys.size == 1) Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, keys[0]) else Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_MULTI_VCARD_URI, Uri.encode(keys.joinToString(":")))
        }
        fun idOf(c: Context, u: Uri): Long? = try {
            when {
                u.authority != ContactsContract.AUTHORITY -> null
                c.contentResolver.getType(u) == ContactsContract.RawContacts.CONTENT_ITEM_TYPE -> c.contentResolver.query(u, arrayOf("contact_id"), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
                else -> c.contentResolver.query(u, arrayOf(if (u.pathSegments.firstOrNull() == "data") "contact_id" else "_id"), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
            }
        } catch (e: Exception) { null }
    }
}

/** A set of people by name: the groups Android keeps, those of one name as one. */
class Crowd(val name: String, val ids: List<Long>, val members: List<Long>)
object Crowds {
    fun all(c: Context): List<Crowd> {
        val by = LinkedHashMap<String, ArrayList<Long>>()
        c.contentResolver.query(ContactsContract.Groups.CONTENT_URI, arrayOf("_id", "title"), "deleted=0 AND favorites=0 AND auto_add=0", null, "title COLLATE LOCALIZED")?.use { while (it.moveToNext()) by.getOrPut(it.getString(1)?.removePrefix(GOOGLE) ?: continue) { ArrayList() } += it.getLong(0) }
        val who = HashMap<Long, ArrayList<Long>>()
        c.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf("contact_id", "data1"), "mimetype=?", arrayOf(GroupMembership.CONTENT_ITEM_TYPE), null)?.use { while (it.moveToNext()) who.getOrPut(it.getLong(1)) { ArrayList() } += it.getLong(0) }
        return by.map { (n, l) -> Crowd(n, l, l.flatMap { who[it].orEmpty() }.distinct()) }
    }
    /** Named [name] and with just these in it; made where [old] is none. */
    fun keep(c: Context, old: Crowd?, name: String, members: List<Long>) {
        val r = c.contentResolver
        if (old == null) r.insert(ContactsContract.Groups.CONTENT_URI, android.content.ContentValues().apply { put("title", name); put("group_visible", 1) })
        else if (old.name != name) for (g in old.ids) r.update(ContentUris.withAppendedId(ContactsContract.Groups.CONTENT_URI, g), android.content.ContentValues().apply { put("title", name) }, null, null)
        val had = old?.members.orEmpty()
        for (p in members - had.toSet()) join(c, name, p)
        for (p in had - members.toSet()) for (g in old!!.ids) r.delete(ContactsContract.Data.CONTENT_URI, "contact_id=$p AND mimetype=? AND data1=$g", arrayOf(GroupMembership.CONTENT_ITEM_TYPE))
    }
    /** Each account has groups of its own, and takes nobody from another's: the one of this name with the person's account, made if there is none. */
    fun join(c: Context, name: String, person: Long) {
        val r = c.contentResolver; val l = Card.raws(c, person); val raw = l.firstOrNull { Accounts.writes(c, it) } ?: l.firstOrNull() ?: return
        val at = if (raw.type == null) "account_type IS NULL" else "account_type=? AND account_name=?"; val by = arrayOf(name, GOOGLE + name) + if (raw.type == null) emptyArray() else arrayOf(raw.type, raw.account.orEmpty())
        val id = r.query(ContactsContract.Groups.CONTENT_URI, arrayOf("_id"), "deleted=0 AND title IN (?,?) AND $at", by, "_id")?.use { if (it.moveToFirst()) it.getLong(0) else null }
            ?: ContentUris.parseId(r.insert(ContactsContract.Groups.CONTENT_URI, android.content.ContentValues().apply { put("title", name); put("group_visible", 1); put("account_name", raw.account); put("account_type", raw.type) }) ?: return)
        r.insert(ContactsContract.Data.CONTENT_URI, android.content.ContentValues().apply { put("raw_contact_id", raw.id); put("mimetype", GroupMembership.CONTENT_ITEM_TYPE); put("data1", id) })
    }
    /** How Google's own groups are named. */
    private const val GOOGLE = "System Group: "
    fun drop(c: Context, g: Crowd) { for (i in g.ids) c.contentResolver.delete(ContentUris.withAppendedId(ContactsContract.Groups.CONTENT_URI, i), null, null) }
}
