package dev.tenshell.people

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.util.LruCache
import dev.tenshell.hub.People
import dev.tenshell.kit.Desk
import dev.tenshell.system.Go
import java.text.Collator

class Number(val number: String, val type: Int, val kind: String) {
    /** One to call or text: no fax, no pager. */
    val speaks get() = type !in setOf(Phone.TYPE_FAX_HOME, Phone.TYPE_FAX_WORK, Phone.TYPE_OTHER_FAX, Phone.TYPE_PAGER, Phone.TYPE_WORK_PAGER)
}
class Person(val id: Long, val name: String, val picture: String?, val dear: Boolean, val company: String, val numbers: List<Number>) {
    /** The letter it stands under. */
    val letter: String = name.trim().firstOrNull()?.takeIf { it.isLetter() }?.let { Match.plain(it).uppercase() } ?: "#"
}

/** Everyone in the phone's contacts, by name. Read once and again when they change. */
class Book private constructor(private val c: Context) {
    @Volatile var all = listOf<Person>(); private set
    @Volatile var read = false; private set
    val changed = ArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val load = Runnable { Desk.work.execute { val l = try { people() } catch (e: Exception) { emptyList() }; main.post { all = l; read = true; faces.evictAll(); changed.toList().forEach { it() } } } }
    private val faces = LruCache<Long, Any>(200)

    init {
        c.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, object : ContentObserver(main) { override fun onChange(self: Boolean) = soon(250) })
        soon(0)
    }
    fun soon(wait: Long) { main.removeCallbacks(load); main.postDelayed(load, wait) }

    private fun people(): List<Person> {
        val numbers = HashMap<Long, ArrayList<Number>>(); val works = HashMap<Long, String>()
        c.contentResolver.query(Phone.CONTENT_URI, arrayOf("contact_id", Phone.NUMBER, Phone.TYPE, Phone.LABEL), null, null, "is_super_primary DESC, _id")?.use {
            while (it.moveToNext()) {
                val n = it.getString(1)?.trim().orEmpty(); if (n.isEmpty()) continue
                val l = numbers.getOrPut(it.getLong(0)) { ArrayList() }
                if (l.none { x -> same(x.number, n) }) l += Number(n, it.getInt(2), Phone.getTypeLabel(c.resources, it.getInt(2), it.getString(3)).toString())
            }
        }
        c.contentResolver.query(ContactsContract.Data.CONTENT_URI, arrayOf("contact_id", Organization.COMPANY), "mimetype=?", arrayOf(Organization.CONTENT_ITEM_TYPE), null)?.use {
            while (it.moveToNext()) it.getString(1)?.takeIf(String::isNotBlank)?.let { w -> works.putIfAbsent(it.getLong(0), w) }
        }
        val out = ArrayList<Person>()
        c.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf("_id", "display_name", "photo_thumb_uri", "starred"), null, null, null)?.use {
            while (it.moveToNext()) { val id = it.getLong(0); out += Person(id, it.getString(1)?.trim() ?: numbers[id]?.firstOrNull()?.number.orEmpty(), it.getString(2), it.getInt(3) == 1, works[id].orEmpty(), numbers[id].orEmpty()) }
        }
        val order = Collator.getInstance()
        return out.sortedWith(compareBy<Person>({ it.letter == "#" }, { it.letter }).thenComparator { a, b -> order.compare(a.name, b.name) })
    }

    fun person(id: Long) = all.firstOrNull { it.id == id }
    fun of(number: String) = if (number.isBlank()) null else all.firstOrNull { p -> p.numbers.any { same(it.number, number) } }

    /** Their picture; null the first time, while it is fetched. */
    fun face(p: Person?, then: () -> Unit): Bitmap? {
        val u = p?.picture ?: return null
        when (val f = faces.get(p.id)) {
            is Bitmap -> return f
            null -> { faces.put(p.id, this); Desk.work.execute { val b = People.face(c, Uri.parse(u)); main.post { if (b != null) { faces.put(p.id, b); then() } } } }
        }
        return null
    }

    fun dear(p: Person, on: Boolean) = Desk.work.execute { c.contentResolver.update(uri(p.id), ContentValues().apply { put("starred", if (on) 1 else 0) }, null, null) }
    fun delete(ids: Collection<Long>) = Desk.work.execute { for (id in ids) c.contentResolver.delete(uri(id), null, null) }

    companion object {
        private var one: Book? = null
        fun of(c: Context): Book = one ?: Book(c.applicationContext).also { one = it }
        fun uri(id: Long): Uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id)
        fun same(a: String, b: String) = a == b || Match.same(a, b)

        fun view(c: Context, id: Long) = go(c, Intent(Intent.ACTION_VIEW, uri(id)))
        /** A number that is nobody's yet: a new contact, or one more number of someone. */
        fun add(c: Context, number: String, name: String = "") = go(c, Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ContactsContract.Intents.Insert.PHONE, number).apply { if (name.isNotEmpty()) putExtra(ContactsContract.Intents.Insert.NAME, name) })
        fun create(c: Context) = go(c, Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI))
        private fun go(c: Context, i: Intent) { try { c.startActivity(i, Go.plain()) } catch (e: ActivityNotFoundException) {} }
    }
}
