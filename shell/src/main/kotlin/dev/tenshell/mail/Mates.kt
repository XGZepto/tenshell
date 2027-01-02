package dev.tenshell.mail

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.view.View
import dev.tenshell.hub.People
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Mate
import dev.tenshell.kit.Pages
import dev.tenshell.people.Cards
import dev.tenshell.people.ChoosePage

/** Finds people by name or email address for a row of recipients. */
class Mates(private val context: Context, private val on: View, private val pages: () -> Pages) {
    fun mate(w: Whose): Mate { val one = People.of(context, w.at); return Mate(w.at, one?.name ?: w.called, "", one?.face, Whose.good(w.at)) }
    fun mate(t: String): Mate = Whose.written(t)?.let(::mate) ?: Mate(t, t, good = false)
    fun find(q: String, got: (List<Mate>) -> Unit) = Desk.work.execute {
        val out = ArrayList<Mate>(); val seen = HashSet<String>()
        try {
            context.contentResolver.query(Uri.withAppendedPath(ContactsContract.CommonDataKinds.Email.CONTENT_FILTER_URI, Uri.encode(q)), arrayOf("display_name", "data1", "data2", "data3", "photo_thumb_uri"), null, null, "display_name")?.use { c ->
                while (c.moveToNext() && out.size < 30) {
                    val at = c.getString(1)?.trim() ?: continue; if (!seen.add(at.lowercase())) continue
                    out += Mate(at, c.getString(0) ?: at, ContactsContract.CommonDataKinds.Email.getTypeLabel(context.resources, c.getInt(2), c.getString(3)).toString(), c.getString(4)?.let { People.face(context, Uri.parse(it)) }, Whose.good(at))
                }
            }
        } catch (e: Exception) {}
        for (w in Letters.of(context).known(q)) if (out.size < 30 && seen.add(w.at.lowercase())) out += mate(w)
        if (Whose.good(q) && seen.add(q.lowercase())) out.add(0, mate(q))
        on.post { got(out) }
    }
    fun held(m: Mate): List<Act> { val one = People.of(context, m.at); return listOf(if (one != null) Act("View Contact", "contact-open") { Cards.view(pages(), one.id) } else Act("Add to Contact", "contact-add") { Cards.add(pages(), m.at, m.name.takeIf { it != m.at }.orEmpty(), true) }) }
    fun more(add: (Mate) -> Unit) = pages().push(ChoosePage(context, "Choose Contact", { true }) { p ->
        Desk.work.execute {
            val l = ArrayList<Pair<String, String>>()
            context.contentResolver.query(ContactsContract.CommonDataKinds.Email.CONTENT_URI, arrayOf("data1", "data2", "data3"), "contact_id=?", arrayOf("${p.id}"), null)?.use { c -> while (c.moveToNext()) c.getString(0)?.let { l += it to ContactsContract.CommonDataKinds.Email.getTypeLabel(context.resources, c.getInt(1), c.getString(2)).toString() } }
            on.post { if (l.isEmpty()) pages().toast.say("No email address") else if (l.size == 1) add(mate(l[0].first)) else pages().menu.open(l.map { (at, kind) -> Act("$kind  $at", "at") { add(mate(at)) } }) }
        }
    })
}
