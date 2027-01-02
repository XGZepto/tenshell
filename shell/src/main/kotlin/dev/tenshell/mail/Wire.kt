package dev.tenshell.mail

import com.sun.mail.imap.IMAPFolder
import com.sun.mail.imap.IMAPStore
import java.util.Date
import java.util.Properties
import javax.mail.Address
import javax.mail.AuthenticationFailedException
import javax.mail.FetchProfile
import javax.mail.Flags
import javax.mail.Folder
import javax.mail.Message
import javax.mail.MessagingException
import javax.mail.SendFailedException
import javax.mail.Session
import javax.mail.UIDFolder
import javax.mail.internet.MimeMessage
import javax.mail.search.BodyTerm
import javax.mail.search.ComparisonTerm
import javax.mail.search.FromStringTerm
import javax.mail.search.OrTerm
import javax.mail.search.ReceivedDateTerm
import javax.mail.search.RecipientStringTerm
import javax.mail.search.SubjectTerm
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

enum class Safe(val words: String) { TLS("SSL"), START("StartTLS"), NONE("None") }
class Place(val host: String, val port: Int, val safe: Safe) { override fun toString() = "$host:$port:${safe.name}"
    companion object { fun of(s: String) = s.split(':').let { Place(it[0], it[1].toInt(), Safe.valueOf(it[2])) } } }

/** The purpose of a folder. */
enum class Role { INBOX, DRAFTS, SENT, OUT, ARCHIVE, JUNK, TRASH, ANY }
class Shelf(val path: String, val name: String, val role: Role, val opens: Boolean, val mark: Char)

/** The server connection of one mailbox, to fetch, file and send messages. One thread at a time. */
class Wire(private val user: String, private val secret: String, private val incoming: Place, private val outgoing: Place, private val patient: Boolean = false,
    /** For token sign-in, gets a new token in place of a rejected one. */
    private val renew: ((String?) -> String)? = null) : AutoCloseable {
    /** Checks that the certificate matches the host name, which the mail library does not do by default. */
    private inner class Sure(private val by: SSLSocketFactory) : SSLSocketFactory() {
        private fun java.net.Socket.sure() = mine().apply { (this as SSLSocket).sslParameters = sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" } }
        override fun createSocket() = by.createSocket().sure()
        override fun createSocket(s: java.net.Socket?, host: String?, port: Int, close: Boolean) = by.createSocket(s, host, port, close).sure()
        override fun createSocket(host: String?, port: Int) = by.createSocket(host, port).sure()
        override fun createSocket(host: String?, port: Int, l: java.net.InetAddress?, lp: Int) = by.createSocket(host, port, l, lp).sure()
        override fun createSocket(host: java.net.InetAddress?, port: Int) = by.createSocket(host, port).sure()
        override fun createSocket(host: java.net.InetAddress?, port: Int, l: java.net.InetAddress?, lp: Int) = by.createSocket(host, port, l, lp).sure()
        override fun getDefaultCipherSuites(): Array<String> = by.defaultCipherSuites
        override fun getSupportedCipherSuites(): Array<String> = by.supportedCipherSuites
    }
    private val sockets = java.util.concurrent.CopyOnWriteArrayList<java.net.Socket>()
    private fun java.net.Socket.mine() = apply { sockets.removeAll { it.isClosed }; sockets += this }
    /** Plain connections, as the start of StartTLS. */
    private inner class Open(private val by: javax.net.SocketFactory) : javax.net.SocketFactory() {
        override fun createSocket() = by.createSocket().mine()
        override fun createSocket(host: String?, port: Int) = by.createSocket(host, port).mine()
        override fun createSocket(host: String?, port: Int, l: java.net.InetAddress?, lp: Int) = by.createSocket(host, port, l, lp).mine()
        override fun createSocket(host: java.net.InetAddress?, port: Int) = by.createSocket(host, port).mine()
        override fun createSocket(host: java.net.InetAddress?, port: Int, l: java.net.InetAddress?, lp: Int) = by.createSocket(host, port, l, lp).mine()
    }
    private val session: Session = Session.getInstance(Properties().apply {
        fun set(p: String, at: Place) {
            put("mail.$p.host", at.host); put("mail.$p.port", "${at.port}"); put("mail.$p.connectiontimeout", "10000"); put("mail.$p.writetimeout", "60000")
            // A connection that waits for new mail may be silent for a long time.
            if (!patient || p == "smtp") put("mail.$p.timeout", "30000")
            if (at.safe == Safe.TLS) put("mail.$p.ssl.enable", "true") else put("mail.$p.socketFactory", Open(javax.net.SocketFactory.getDefault()))
            if (at.safe == Safe.START) { put("mail.$p.starttls.enable", "true"); put("mail.$p.starttls.required", "true") }
            put("mail.$p.ssl.checkserveridentity", "true"); put("mail.$p.ssl.socketFactory", Sure(SSLSocketFactory.getDefault() as SSLSocketFactory)); put("mail.$p.ssl.protocols", "TLSv1.2 TLSv1.3")
        }
        set("imap", incoming); set("smtp", outgoing)
        put("mail.imap.connectionpoolsize", "1"); put("mail.imap.fetchsize", "262144"); put("mail.imap.partialfetch", "true"); put("mail.imap.peek", "true"); put("mail.imap.statuscachetimeout", "0")
        if (renew != null) { put("mail.imap.auth.mechanisms", "XOAUTH2"); put("mail.smtp.auth.mechanisms", "XOAUTH2") }
        put("mail.smtp.auth", "true"); put("mail.smtp.localhost", "localhost"); put("mail.mime.address.strict", "false"); put("mail.mime.decodetext.strict", "false")
    })
    private var store: IMAPStore? = null
    private var open: IMAPFolder? = null
    private fun store(): IMAPStore { store?.let { if (it.isConnected) return it; close() }; return signed { k -> (session.getStore("imap") as IMAPStore).also { it.connect(incoming.host, incoming.port, user, k) } }.also { store = it } }
    private var key: String? = null
    private fun <T> signed(run: (String) -> T): T {
        val r = renew ?: return run(secret); val k = key ?: r(null).also { key = it }
        return try { run(k) } catch (e: AuthenticationFailedException) { run(r(k).also { key = it }) }
    }

    /** Opens the folder [path] and keeps it open for the next call. */
    fun folder(path: String): IMAPFolder {
        val s = store(); open?.let { if (it.fullName == path && it.isOpen) return it; try { if (it.isOpen) it.close(false) } catch (e: Exception) {} }
        return (s.getFolder(path) as IMAPFolder).also { try { it.open(Folder.READ_WRITE) } catch (e: javax.mail.ReadOnlyFolderException) { it.open(Folder.READ_ONLY) }; open = it }
    }
    /**
     * Ends the connection from any thread, also while another one waits for the server. The sockets go first:
     * the mail library's own close waits for an answer, which a dead connection never gives.
     */
    override fun close() { for (k in sockets) try { k.close() } catch (e: Exception) {}; sockets.clear(); try { open?.forceClose() } catch (e: Exception) {}; open = null; try { store?.close() } catch (e: Exception) {}; store = null }

    fun shelves(): List<Shelf> {
        val all = (store().defaultFolder.list("*")).filterIsInstance<IMAPFolder>()
        val out = all.map { f ->
            val a = try { f.attributes.map { it.lowercase() } } catch (e: Exception) { emptyList() }
            val role = if (f.fullName.equals("INBOX", true)) Role.INBOX else when { "\\drafts" in a -> Role.DRAFTS; "\\sent" in a -> Role.SENT; "\\junk" in a -> Role.JUNK; "\\trash" in a -> Role.TRASH; "\\archive" in a || "\\all" in a -> Role.ARCHIVE; else -> Role.ANY }
            Shelf(f.fullName, if (role == Role.INBOX) "Inbox" else f.name, role, (f.type and Folder.HOLDS_MESSAGES) != 0 && "\\noselect" !in a, f.separator)
        }
        // If the server does not mark special folders, find them by name.
        fun named(l: List<Shelf>, r: Role, vararg names: String) = if (l.any { it.role == r }) l else names.firstNotNullOfOrNull { n -> l.firstOrNull { it.role == Role.ANY && it.opens && it.name.equals(n, true) } }?.let { x -> l.map { if (it === x) Shelf(it.path, it.name, r, it.opens, it.mark) else it } } ?: l
        var l = named(out, Role.DRAFTS, "Drafts", "Draft", "Entwürfe"); l = named(l, Role.SENT, "Sent", "Sent Items", "Sent Messages", "Sent Mail", "Gesendet", "Gesendete Objekte"); l = named(l, Role.JUNK, "Junk", "Spam", "Junk E-mail", "Junk Mail")
        l = named(l, Role.TRASH, "Trash", "Deleted Items", "Deleted Messages", "Deleted", "Bin", "Papierkorb"); return named(l, Role.ARCHIVE, "Archive", "Archives", "Archiv")
    }
    fun make(path: String) { val f = store().getFolder(path); if (!f.exists()) f.create(Folder.HOLDS_MESSAGES) }

    class State(val seen: Boolean, val flag: Boolean, val answered: Boolean, val forwarded: Boolean)
    /** At most [most] messages since [from], newest first, with their flags. */
    fun list(path: String, from: Long, most: Int): Map<Long, State> {
        val f = folder(path); val n = f.messageCount; if (n == 0) return emptyMap()
        val l = if (from > 0) f.search(ReceivedDateTerm(ComparisonTerm.GE, Date(from))).sortedByDescending { it.messageNumber }.take(most) else f.getMessages(maxOf(1, n - most + 1), n).toList().reversed()
        f.fetch(l.toTypedArray(), FetchProfile().apply { add(UIDFolder.FetchProfileItem.UID); add(FetchProfile.Item.FLAGS) })
        return l.filter { !it.isExpunged }.associate { val g = it.flags; f.getUID(it) to State(g.contains(Flags.Flag.SEEN), g.contains(Flags.Flag.FLAGGED), g.contains(Flags.Flag.ANSWERED), g.contains("\$Forwarded")) }
    }
    fun heads(path: String, uids: List<Long>): List<Head> {
        val f = folder(path); val l = f.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray()
        f.fetch(l, FetchProfile().apply { add(UIDFolder.FetchProfileItem.UID); add(FetchProfile.Item.FLAGS); add(FetchProfile.Item.ENVELOPE); add(FetchProfile.Item.CONTENT_INFO); add(FetchProfile.Item.SIZE); for (h in listOf("From", "Sender", "To", "Cc", "Bcc", "Reply-To", "References", "In-Reply-To", "Message-ID", "Importance", "X-Priority", "X-MSMail-Priority")) add(h) })
        return l.mapNotNull { m -> try { Mime.head(m, f.getUID(m)) } catch (e: javax.mail.MessageRemovedException) { null } }
    }
    fun find(path: String, uid: Long): Message? = folder(path).getMessageByUID(uid)
    fun mark(path: String, uids: List<Long>, flag: Flags, on: Boolean) { val f = folder(path); val l = f.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray(); if (l.isNotEmpty()) f.setFlags(l, flag, on) }
    fun move(path: String, uids: List<Long>, to: String) {
        val f = folder(path); val l = f.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray(); if (l.isEmpty()) return
        if (store().hasCapability("MOVE")) f.moveMessages(l, store().getFolder(to)) else { f.copyMessages(l, store().getFolder(to)); f.setFlags(l, Flags(Flags.Flag.DELETED), true); f.expunge(l) }
    }
    fun erase(path: String, uids: List<Long>) { val f = folder(path); val l = f.getMessagesByUID(uids.toLongArray()).filterNotNull().toTypedArray(); if (l.isEmpty()) return; f.setFlags(l, Flags(Flags.Flag.DELETED), true); if (store().hasCapability("UIDPLUS")) f.expunge(l) else f.expunge() }
    fun add(path: String, m: MimeMessage, flags: Flags) { m.setFlags(flags, true); (store().getFolder(path) as IMAPFolder).appendMessages(arrayOf(m)) }
    /** Messages whose sender, recipients, subject or text contain [words]. */
    fun search(path: String, words: String, most: Int): List<Long> {
        val f = folder(path); val l = f.search(OrTerm(arrayOf(FromStringTerm(words), RecipientStringTerm(Message.RecipientType.TO, words), SubjectTerm(words), BodyTerm(words))))
        val t = l.sortedByDescending { it.messageNumber }.take(most).toTypedArray(); f.fetch(t, FetchProfile().apply { add(UIDFolder.FetchProfileItem.UID) }); return t.map { f.getUID(it) }
    }

    fun check() { store(); post().close() }
    private fun post() = signed { k -> session.getTransport("smtp").also { it.connect(outgoing.host, outgoing.port, user, k) } }
    fun send(m: MimeMessage) {
        val all: Array<Address> = m.allRecipients; val hidden = m.getHeader("Bcc")
        // Bcc recipients stay hidden.
        m.removeHeader("Bcc"); try { post().use { it.sendMessage(m, all) } } finally { hidden?.forEach { m.addHeader("Bcc", it) } }
    }

    companion object {
        fun to(c: android.content.Context, user: String, secret: String, incoming: Place, outgoing: Place, patient: Boolean = false) =
            if (secret == Google.SIGN) c.applicationContext.let { a -> Wire(user, "", incoming, outgoing, patient) { old -> Google.key(a, user, old) } } else Wire(user, secret, incoming, outgoing, patient)

        /** True if the server permanently rejects the message. A 4xx reply is only temporary. */
        fun never(e: Throwable): Boolean {
            val all = ArrayList<Throwable>(); var x: Throwable? = e
            while (x != null && all.size < 40) { all += x; x = (x as? MessagingException)?.nextException ?: x.cause }
            val codes = all.mapNotNull { when (it) { is com.sun.mail.smtp.SMTPSendFailedException -> it.returnCode; is com.sun.mail.smtp.SMTPAddressFailedException -> it.returnCode; is com.sun.mail.smtp.SMTPSenderFailedException -> it.returnCode; else -> null } }
            return if (codes.isNotEmpty()) codes.any { it in 500..599 } else all.any { it is SendFailedException || it is javax.mail.internet.AddressException }
        }
        /** A short reason for the failure. */
        fun why(e: Throwable): String {
            var x: Throwable? = e; while (x != null) {
                if (x is AuthenticationFailedException) return "Password Required"
                if (x is javax.net.ssl.SSLException || x is java.security.cert.CertificateException) return "Server Not Trusted"
                if (x is java.net.UnknownHostException) return "Server Not Found"
                x = (x as? javax.mail.MessagingException)?.nextException ?: x.cause
            }
            return "Not Connected"
        }
    }
}
