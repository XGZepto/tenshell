package dev.tenshell.people

import android.content.ContentProviderOperation
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import java.io.ByteArrayOutputStream
import java.time.LocalDate

/** Contacts as files keep them (vCard 2.1, 3.0 and 4.0). */
object Vcard {
    fun read(b: ByteArray): List<Given> = parse(String(b, Charsets.UTF_8), ::picture)
    private fun picture(b: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(b, 0, b.size)

    fun parse(text: String, picture: (ByteArray) -> Bitmap? = { null }): List<Given> {
        // Folded lines are one: a space begins the rest, and "=" ends a quoted-printable one that goes on.
        val lines = ArrayList<String>()
        for (l in text.split("\r\n", "\n", "\r")) {
            val o = lines.lastOrNull()
            if (o != null && (l.startsWith(" ") || l.startsWith("\t"))) lines[lines.size - 1] = o + l.drop(1)
            else if (o != null && o.endsWith("=") && "QUOTED-PRINTABLE" in o.substringBefore(':').uppercase()) lines[lines.size - 1] = o.dropLast(1) + l
            else lines += l
        }
        val out = ArrayList<Given>(); var g: Made? = null
        for (l in lines) {
            val at = l.indexOf(':'); if (at < 0) continue
            val head = l.substring(0, at).split(';'); val what = head[0].substringAfterLast('.').uppercase(); val how = head.drop(1).joinToString(";").uppercase(); var v = l.substring(at + 1)
            if (what == "BEGIN") { g = Made(); continue }
            val m = g ?: continue
            if ("QUOTED-PRINTABLE" in how) v = quoted(v, Regex("CHARSET=([^;]+)").find(how)?.groupValues?.get(1))
            fun kind(home: Int, work: Int, other: Int) = if ("WORK" in how) work else if ("HOME" in how) home else other
            when (what) {
                "FN" -> m.name = plain(v)
                "N" -> parts(v).let { p -> m.made = listOf(p.getOrNull(3), p.getOrNull(1), p.getOrNull(2), p.getOrNull(0)).filterNot { it.isNullOrBlank() }.joinToString(" ") }
                "ORG" -> m.company = parts(v).firstOrNull().orEmpty()
                "TITLE" -> m.job = plain(v)
                "TEL" -> plain(v.removePrefix("tel:")).takeIf { it.isNotBlank() }?.let { m.numbers += it to if ("FAX" in how) kind(Phone.TYPE_FAX_HOME, Phone.TYPE_FAX_WORK, Phone.TYPE_OTHER_FAX) else if ("PAGER" in how) Phone.TYPE_PAGER else if ("CELL" in how) Phone.TYPE_MOBILE else kind(Phone.TYPE_HOME, Phone.TYPE_WORK, Phone.TYPE_OTHER) }
                "EMAIL" -> plain(v).takeIf { it.isNotBlank() }?.let { m.mails += it to kind(Email.TYPE_HOME, Email.TYPE_WORK, Email.TYPE_OTHER) }
                "ADR" -> if (m.place.isEmpty()) m.place = parts(v).filter { it.isNotBlank() }.joinToString(", ")
                "URL" -> m.web = plain(v)
                "NOTE" -> m.note = plain(v)
                "BDAY" -> day(v)?.let { m.days += it to Event.TYPE_BIRTHDAY }
                "ANNIVERSARY" -> day(v)?.let { m.days += it to Event.TYPE_ANNIVERSARY }
                "PHOTO" -> if ("BASE64" in how || "ENCODING=B" in how || v.startsWith("data:")) m.picture = try { picture(java.util.Base64.getMimeDecoder().decode(v.substringAfter("base64,"))) } catch (e: Exception) { null }
                "END" -> { out += Given(m.name.ifBlank { m.made }, m.company, m.job, m.numbers, m.mails, m.place, m.note, m.web, m.days, m.picture); g = null }
            }
        }
        return out
    }
    private class Made { var name = ""; var made = ""; var company = ""; var job = ""; val numbers = ArrayList<Pair<String, Int>>(); val mails = ArrayList<Pair<String, Int>>(); var place = ""; var note = ""; var web = ""; val days = ArrayList<Pair<LocalDate, Int>>(); var picture: Bitmap? = null }
    private fun day(v: String) = v.take(10).let { s -> try { LocalDate.parse(if ('-' in s) s else "${s.take(4)}-${s.substring(4, 6)}-${s.substring(6, 8)}") } catch (e: Exception) { null } }
    private fun plain(v: String) = parts(v, false).firstOrNull().orEmpty().trim()
    /** Cut at the semicolons that are not escaped. */
    private fun parts(v: String, cut: Boolean = true): List<String> {
        val out = ArrayList<String>(); val b = StringBuilder(); var n = 0
        while (n < v.length) { val c = v[n]; if (c == '\\' && n + 1 < v.length) { n++; b.append(if (v[n] == 'n' || v[n] == 'N') '\n' else v[n]) } else if (c == ';' && cut) { out += b.toString(); b.setLength(0) } else b.append(c); n++ }
        return out + b.toString()
    }
    private fun quoted(v: String, set: String?): String {
        val b = ByteArrayOutputStream(); var n = 0
        while (n < v.length) { val h = if (v[n] == '=' && n + 2 < v.length) v.substring(n + 1, n + 3).toIntOrNull(16) else null; if (h != null) { b.write(h); n += 3 } else { b.write(v[n].toString().toByteArray()); n++ } }
        return String(b.toByteArray(), try { java.nio.charset.Charset.forName(set ?: "UTF-8") } catch (e: Exception) { Charsets.UTF_8 })
    }

    fun keep(c: Context, g: Given) {
        val at = Accounts.all(c).first()
        val ops = arrayListOf(ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI).withValue("account_name", at.name).withValue("account_type", at.type).build())
        fun put(mime: String, vararg v: Pair<String, Any?>) { if (v[0].second != "") ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference("raw_contact_id", 0).withValue("mimetype", mime).apply { for ((k, x) in v) withValue(k, x) }.build() }
        put(StructuredName.CONTENT_ITEM_TYPE, "data1" to g.name)
        if (g.company.isNotEmpty() || g.job.isNotEmpty()) put(Organization.CONTENT_ITEM_TYPE, "data1" to g.company.ifEmpty { null }, "data4" to g.job.ifEmpty { null })
        for ((n, t) in g.numbers) put(Phone.CONTENT_ITEM_TYPE, "data1" to n, "data2" to t); for ((n, t) in g.mails) put(Email.CONTENT_ITEM_TYPE, "data1" to n, "data2" to t)
        put(StructuredPostal.CONTENT_ITEM_TYPE, "data1" to g.place, "data2" to StructuredPostal.TYPE_HOME); put(Website.CONTENT_ITEM_TYPE, "data1" to g.web, "data2" to Website.TYPE_OTHER); put(Note.CONTENT_ITEM_TYPE, "data1" to g.note)
        for ((d, t) in g.days) put(Event.CONTENT_ITEM_TYPE, "data1" to d.toString(), "data2" to t)
        g.picture?.let { b -> val o = ByteArrayOutputStream(); val s = minOf(1f, 480f / maxOf(b.width, b.height)); Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true).compress(Bitmap.CompressFormat.JPEG, 90, o); ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference("raw_contact_id", 0).withValue("mimetype", Photo.CONTENT_ITEM_TYPE).withValue("data15", o.toByteArray()).build() }
        c.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
    }
}
