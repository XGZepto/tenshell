package dev.tenshell.mail

import android.content.Context
import java.text.DateFormat
import java.util.Date

/** How to reply to or forward a message. */
object Answer {
    fun named(subject: String, on: Boolean): String { val p = if (on) "Fw: " else "Re: "; return if (Regex(if (on) "(?i)^(fw|fwd|wg):.*" else "(?i)^(re|aw|sv):.*").matches(subject)) subject else p + subject }
    /** Reply goes to the sender or the Reply-To address. For your own message it goes to its recipients. */
    fun to(l: Letter, mine: String): List<Whose> = if (l.who.at.equals(mine, true)) l.to else l.reply.ifEmpty { listOf(l.who) }
    fun all(l: Letter, mine: String): Pair<List<Whose>, List<Whose>> {
        val seen = hashSetOf(mine.lowercase()); fun some(x: List<Whose>) = x.filter { seen.add(it.at.lowercase()) }
        val to = some(to(l, mine) + if (l.who.at.equals(mine, true)) emptyList() else l.to); return to to some(l.cc)
    }
    private fun lines(l: Letter): List<Pair<String, String>> {
        fun many(w: List<Whose>) = w.joinToString("; ") { it.called }
        return listOf("From:" to if (l.who.name.isEmpty()) l.who.at else "${l.who.name} <${l.who.at}>", "Sent:" to DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT).format(Date(l.time)), "To:" to many(l.to), "Cc:" to many(l.cc), "Subject:" to l.subject).filter { it.second.isNotEmpty() }
    }
    /** The original message, quoted under BlackBerry 10's "Original Message" line. */
    fun text(l: Letter, b: Body) = "-------- Original Message --------\n" + lines(l).joinToString("\n") { "${it.first} ${it.second}" } + "\n\n" + b.text
    fun html(l: Letter, b: Body) = "<div style=\"border-top:1px solid #b5c4df;padding-top:3px;margin-top:12px;font-size:10pt\">" + lines(l).joinToString("<br>") { "<b>${it.first}</b> ${Mime.escape(it.second)}" } + "</div><br>" + (b.html?.let(Mime::inner) ?: Mime.html(b.text))
    fun refs(l: Letter) = (l.refs + l.mid).distinct().let { if (it.size > 20) it.take(1) + it.takeLast(19) else it }

    /** A one-line reply, as sent from the lock screen. */
    fun short(c: Context, l: Letter, words: String): Mime.Letter {
        val b = Letters.of(c).box(l.box)!!; val body = Letters.of(c).body(l.id); val text = words + sign(b)
        return Mime.Letter(Whose(b.name, b.address), to(l, b.address), emptyList(), emptyList(), named(l.subject, false), if (body != null) "$text\n\n${text(l, body)}" else text, body?.html?.let { Mime.html(text) + "<br>" + html(l, body) }, emptyList(), l.mid, refs(l))
    }
    fun sign(b: Box) = if (b.sign.isBlank()) "" else "\n\n${b.sign}"
}
