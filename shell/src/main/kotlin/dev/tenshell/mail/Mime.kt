package dev.tenshell.mail

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Date
import java.util.Properties
import java.util.UUID
import javax.activation.DataHandler
import javax.activation.DataSource
import javax.mail.Flags
import javax.mail.Message
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.internet.ContentType
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart
import javax.mail.internet.MimeUtility

/** A file in a letter. [path]: the way to it through the letter's parts. [cid]: a picture its text shows by this name. */
class Piece(val path: String, val name: String, val type: String, val size: Long, val cid: String?)

/** Someone's address, and what they are called. */
class Whose(val name: String, val at: String) {
    val called get() = name.ifEmpty { at }
    override fun toString() = if (name.isEmpty()) at else "${name.replace("\t", " ")}\t$at"
    companion object {
        fun of(s: String) = s.split('\t').let { if (it.size > 1) Whose(it[0], it[1]) else Whose("", s) }
        fun all(s: String?): List<Whose> = s.orEmpty().split('\n').filter { it.isNotEmpty() }.map(::of)
        /** As an address is written by hand: a name with it, or not. */
        fun written(s: String): Whose? = try { InternetAddress.parse(s, false).singleOrNull()?.let { Whose(it.personal.orEmpty().trim(), it.address) }?.takeIf { good(it.at) } } catch (e: Exception) { null }
        fun good(at: String) = Regex("[^\\s@<>,;\"()]+@[^\\s@<>,;\"()]+\\.[^\\s@<>,;\"().]{2,}").matches(at)
    }
}

/** What a letter's first lines say, before its text is brought. */
class Head(
    val uid: Long, val mid: String, val refs: List<String>, val who: Whose, val to: List<Whose>, val cc: List<Whose>, val bcc: List<Whose>, val reply: List<Whose>, val subject: String, val time: Long,
    val seen: Boolean, val flag: Boolean, val answered: Boolean, val forwarded: Boolean, val rank: Int, val size: Long, val pieces: List<Piece>, val texts: List<Piece>,
) {
    /** All letters that answer one another have this in common. */
    val thread get() = refs.firstOrNull() ?: mid
}

/** Reads and writes letters as they go over the wire. */
object Mime {
    /** Rank of its importance: 1 high, 0 as any, -1 low. */
    private fun rank(m: Message): Int {
        val s = (m.first("Importance") ?: m.first("X-Priority") ?: m.first("X-MSMail-Priority") ?: "").lowercase()
        return if (s.startsWith("high") || s.startsWith("1") || s.startsWith("2")) 1 else if (s.startsWith("low") || s.startsWith("5") || s.startsWith("4")) -1 else 0
    }
    private fun Part.first(name: String): String? = try { getHeader(name)?.firstOrNull() } catch (e: Exception) { null }
    private fun ids(s: String?) = Regex("<[^<>\\s]+>").findAll(s.orEmpty()).map { it.value }.toList()
    private fun people(m: Message, of: String): List<Whose> = try {
        InternetAddress.parseHeader(m.getHeader(of)?.joinToString(",").orEmpty(), false).filter { !it.isGroup && !it.address.isNullOrBlank() }.map { Whose(clean(it.personal.orEmpty()).takeIf { n -> n != it.address }.orEmpty(), it.address) }
    } catch (e: Exception) { emptyList() }
    /** One line, whatever was put in it. */
    fun clean(s: String) = s.filter { it >= ' ' || it == '\t' || it == '\n' }.replace(Regex("\\s+"), " ").trim().trim('"').trim()

    fun head(m: Message, uid: Long): Head {
        val tree = tree(m)
        val refs = (ids(m.first("References")) + ids(m.first("In-Reply-To"))).distinct()
        val mid = ids(m.first("Message-ID")).firstOrNull() ?: "<${uid}.${m.sentDate?.time ?: 0}@none>"
        val f = m.flags; val from = people(m, "From").ifEmpty { people(m, "Sender") }
        return Head(uid, mid, refs, from.firstOrNull() ?: Whose("Unknown", ""), people(m, "To"), people(m, "Cc"), people(m, "Bcc"), people(m, "Reply-To"), try { clean(m.subject.orEmpty()) } catch (e: Exception) { "" },
            (m.receivedDate ?: m.sentDate ?: Date()).time.coerceAtMost(System.currentTimeMillis()), f.contains(Flags.Flag.SEEN), f.contains(Flags.Flag.FLAGGED), f.contains(Flags.Flag.ANSWERED), f.contains("\$Forwarded"),
            rank(m), m.size.toLong(), tree.files, tree.texts)
    }

    private class Tree { val files = ArrayList<Piece>(); val texts = ArrayList<Piece>() }
    private fun tree(m: Part) = Tree().also { try { walk(m, "", it) } catch (e: Exception) {} }
    private fun walk(p: Part, path: String, out: Tree) {
        val away = Part.ATTACHMENT.equals(try { p.disposition } catch (e: Exception) { null }, true)
        val type = try { ContentType(p.contentType).baseType.lowercase() } catch (e: Exception) { "application/octet-stream" }
        if (type.startsWith("multipart/")) {
            val all = p.content as Multipart
            if (type == "multipart/alternative") {
                val each = (0 until all.count).map { n -> Tree().also { walk(all.getBodyPart(n), "$path.$n", it) } }
                val best = each.lastOrNull { t -> t.texts.any { it.type == "text/html" } } ?: each.lastOrNull { it.texts.isNotEmpty() }
                best?.let { out.texts += it.texts }; for (t in each) out.files += t.files
            } else for (n in 0 until all.count) walk(all.getBodyPart(n), "$path.$n", out)
            return
        }
        val file = name(p)
        if (!away && (type == "text/plain" || type == "text/html") && (file == null || path.isEmpty())) { out.texts += Piece(path, "", type, p.size.toLong(), null); return }
        val cid = p.first("Content-ID")?.trim()?.trim('<', '>')
        val end = when { type == "message/rfc822" -> "Message.eml"; type == "text/calendar" -> "Invitation.ics"; type.startsWith("image/") -> "Picture.${type.substringAfter('/').substringBefore('+')}"; else -> "File" }
        if (type == "application/pgp-signature" || type == "application/pkcs7-signature") return
        // What is written over the wire is a third longer than the file.
        val size = p.size.toLong().let { if ("base64".equals(p.first("Content-Transfer-Encoding"), true) || (p as? javax.mail.internet.MimePart)?.encoding.equals("base64", true)) it * 73 / 100 else it }
        out.files += Piece(path, file ?: end, type, size, if (away) null else cid)
    }
    private fun name(p: Part): String? = try { p.fileName?.let { clean(try { MimeUtility.decodeText(it) } catch (e: Exception) { it }) }?.substringAfterLast('/')?.substringAfterLast('\\')?.ifEmpty { null } } catch (e: Exception) { null }

    fun part(m: Part, path: String): Part { var p = m; for (n in path.split('.').filter { it.isNotEmpty() }) p = (p.content as Multipart).getBodyPart(n.toInt()); return p }

    /** The words of a text part, whatever alphabet it says it is in. */
    fun words(p: Part, most: Int = 1_500_000): String {
        val b = p.inputStream.use { it.some(most) }; val named = try { ContentType(p.contentType).getParameter("charset") } catch (e: Exception) { null }
        val set = try { named?.let { Charset.forName(MimeUtility.javaCharset(it.trim('"', '\''))) } } catch (e: Exception) { null }
        if (set != null && set != Charsets.US_ASCII) return String(b, set)
        val s = String(b, Charsets.UTF_8); return if ('\uFFFD' in s) String(b, Charsets.ISO_8859_1) else s
    }
    private fun InputStream.some(most: Int): ByteArray { val o = ByteArrayOutputStream(); val b = ByteArray(16384); while (o.size() < most) { val n = read(b); if (n < 0) break; o.write(b, 0, n) }; return o.toByteArray() }

    // ---- words and their looks

    /** What a letter says, without how it looks. */
    fun plain(html: String): String {
        var s = html.replace(Regex("(?is)<!--.*?-->"), "").replace(Regex("(?is)<(head|style|script|title)\\b.*?</\\1\\s*>"), "").replace(Regex("\\s+"), " ")
        s = s.replace(Regex("(?i)<li\\b[^>]*>"), "\n- ").replace(Regex("(?i)<br\\s*/?>"), "\n").replace(Regex("(?i)</(p|h[1-6]|table|ul|ol|blockquote)\\s*>"), "\n\n").replace(Regex("(?i)</(div|tr)\\s*>"), "\n").replace(Regex("(?i)</td\\s*>"), " ")
        s = letters(s.replace(Regex("<[^>]*>"), ""))
        return s.replace(Regex("[\\u200B-\\u200D\\uFEFF\\u034F\\u00AD]"), "").split('\n').joinToString("\n") { it.replace('\u00A0', ' ').trim() }.replace(Regex("\n{3,}"), "\n\n").trim()
    }
    private val named = mapOf("amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to "\u00A0", "ndash" to "–", "mdash" to "—", "hellip" to "…", "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”", "bull" to "•", "middot" to "·",
        "copy" to "©", "reg" to "®", "trade" to "™", "euro" to "€", "pound" to "£", "zwnj" to "", "zwj" to "", "shy" to "", "laquo" to "«", "raquo" to "»", "auml" to "ä", "ouml" to "ö", "uuml" to "ü", "Auml" to "Ä", "Ouml" to "Ö", "Uuml" to "Ü", "szlig" to "ß",
        "eacute" to "é", "egrave" to "è", "agrave" to "à", "ccedil" to "ç", "rarr" to "→", "larr" to "←", "times" to "×", "deg" to "°")
    private fun letters(s: String) = Regex("&(#[0-9]+|#[xX][0-9a-fA-F]+|[A-Za-z]+);").replace(s) { m ->
        val e = m.groupValues[1]
        val n = if (e.startsWith("#x") || e.startsWith("#X")) e.drop(2).toIntOrNull(16) else if (e.startsWith("#")) e.drop(1).toIntOrNull() else null
        if (n != null) (if (Character.isValidCodePoint(n) && n > 0) String(Character.toChars(n)) else "") else named[e] ?: m.value
    }
    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private val link = Regex("(?i)\\b((?:https?://|www\\.)[^\\s<>\"]*[^\\s<>\"'.,;:!?)\\]]|[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+)")
    /** Plain words to look at: lines kept, links to press. */
    fun html(text: String): String {
        val o = StringBuilder("<div>"); var at = 0; val t = text.replace("\r\n", "\n").trimEnd()
        for (m in link.findAll(t)) {
            val u = m.value; o.append(escape(t.substring(at, m.range.first)))
            o.append("<a href=\"").append(escape(if ('@' in u && "://" !in u) "mailto:$u" else if (u.startsWith("www.", true)) "https://$u" else u)).append("\">").append(escape(u)).append("</a>"); at = m.range.last + 1
        }
        return o.append(escape(t.substring(at))).append("</div>").toString().replace("\n", "<br>\n").replace("\t", "    ").replace("  ", " &nbsp;")
    }
    /** The inside of a page: what can run, and what would be a page of its own, is taken out. */
    fun inner(html: String): String {
        val style = Regex("(?is)<style\\b[^>]*>.*?</style\\s*>").findAll(html).joinToString("") { it.value }
        val body = Regex("(?is)<body\\b([^>]*)>(.*?)(</body\\s*>|\\z)").find(html)
        val ground = body?.groupValues?.get(1)?.let { a -> Regex("(?i)bgcolor\\s*=\\s*[\"']?(#?\\w+)").find(a)?.groupValues?.get(1)?.let { "background-color:$it;" }.orEmpty() + Regex("(?is)style\\s*=\\s*\"([^\"]*)\"").find(a)?.groupValues?.get(1).orEmpty() }.orEmpty()
        var s = (body?.groupValues?.get(2) ?: html.replace(Regex("(?is)<head\\b.*?</head\\s*>"), "")).replace(Regex("(?is)<style\\b[^>]*>.*?</style\\s*>"), "")
        s = s.replace(Regex("(?is)<(script|iframe|object|embed|applet|noscript)\\b.*?</\\1\\s*>"), "").replace(Regex("(?i)</?(script|iframe|object|embed|applet|base|meta|link|form|html|head|body)\\b[^>]*>"), "")
        return if (ground.isEmpty()) style + s else "$style<div style=\"${ground.replace("\"", "&quot;")}\">$s</div>"
    }
    /** It would bring something from elsewhere, and tell there that it was read. */
    fun reaches(html: String) = Regex("(?i)(src|background|srcset)\\s*=\\s*[\"']?\\s*(https?:)?//|url\\(\\s*[\"']?\\s*(https?:)?//").containsMatchIn(html)

    // ---- written

    /** A file on its way out. */
    class Sent(val name: String, val type: String, val cid: String?, val open: () -> InputStream)
    class Letter(
        val from: Whose, val to: List<Whose>, val cc: List<Whose>, val bcc: List<Whose>, val subject: String, val text: String, val html: String? = null, val files: List<Sent> = emptyList(),
        val answers: String? = null, val refs: List<String> = emptyList(), val rank: Int = 0, val time: Long = System.currentTimeMillis(), val mid: String = fresh(from.at),
    )
    fun fresh(from: String) = "<${UUID.randomUUID()}@${from.substringAfter('@', "mail").ifEmpty { "mail" }}>"
    private fun out(w: Whose) = InternetAddress(w.at, w.name.ifEmpty { null }, "UTF-8")

    fun write(l: Letter, session: Session = Session.getInstance(Properties())): MimeMessage {
        val m = object : MimeMessage(session) { override fun updateMessageID() = setHeader("Message-ID", l.mid) }
        m.setFrom(out(l.from)); m.setRecipients(Message.RecipientType.TO, l.to.map(::out).toTypedArray()); m.setRecipients(Message.RecipientType.CC, l.cc.map(::out).toTypedArray()); m.setRecipients(Message.RecipientType.BCC, l.bcc.map(::out).toTypedArray())
        m.setSubject(l.subject, "UTF-8"); m.sentDate = Date(l.time)
        l.answers?.let { m.setHeader("In-Reply-To", it) }; if (l.refs.isNotEmpty()) m.setHeader("References", MimeUtility.fold(12, l.refs.joinToString(" ")))
        if (l.rank > 0) { m.setHeader("Importance", "high"); m.setHeader("X-Priority", "1") } else if (l.rank < 0) { m.setHeader("Importance", "low"); m.setHeader("X-Priority", "5") }
        val inside = l.files.filter { it.cid != null }; val with = l.files.filter { it.cid == null }
        val words = if (l.html == null) said("text/plain", l.text) else MimeBodyPart().apply {
            val look = if (inside.isEmpty()) said("text/html", l.html) else MimeBodyPart().apply { setContent(MimeMultipart("related").apply { addBodyPart(said("text/html", l.html)); inside.forEach { addBodyPart(file(it)) } }) }
            setContent(MimeMultipart("alternative").apply { addBodyPart(said("text/plain", l.text)); addBodyPart(look) })
        }
        if (with.isEmpty()) { if (l.html == null) m.dataHandler = words.dataHandler.also { m.setHeader("Content-Type", "text/plain; charset=UTF-8") } else m.setContent(words.content as Multipart) }
        else m.setContent(MimeMultipart("mixed").apply { addBodyPart(words); with.forEach { addBodyPart(file(it)) } })
        m.saveChanges(); return m
    }
    private class Held(private val name: String, private val type: String, private val from: () -> InputStream) : DataSource {
        override fun getInputStream() = from(); override fun getOutputStream() = throw UnsupportedOperationException(); override fun getContentType() = type; override fun getName() = name
    }
    private fun said(type: String, s: String) = MimeBodyPart().apply { val b = s.replace("\r\n", "\n").replace("\n", "\r\n").toByteArray(); dataHandler = DataHandler(Held("", "$type; charset=UTF-8") { b.inputStream() }); setHeader("Content-Type", "$type; charset=UTF-8"); setHeader("Content-Transfer-Encoding", if (b.all { it in 9..126 } && s.lines().all { it.length < 900 }) "7bit" else "quoted-printable") }
    private fun file(f: Sent) = MimeBodyPart().apply {
        dataHandler = DataHandler(Held(f.name, f.type, f.open)); setHeader("Content-Type", f.type); setHeader("Content-Transfer-Encoding", "base64")
        fileName = f.name; disposition = if (f.cid != null) Part.INLINE else Part.ATTACHMENT; f.cid?.let { setHeader("Content-ID", "<$it>") }
    }
    fun read(f: File): MimeMessage = f.inputStream().buffered().use { MimeMessage(Session.getInstance(Properties()), it) }
}
