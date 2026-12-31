package dev.tenshell.mail

import android.content.Context
import android.net.DnsResolver
import android.os.CancellationSignal
import android.util.Log
import android.util.Xml
import dev.tenshell.system.TAG
import org.xmlpull.v1.XmlPullParser
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.SSLSocket

/**
 * A mailbox's server settings. [user] is the login name. [sure] means the provider gave them. [page]
 * is where app passwords are made.
 */
class Found(val incoming: Place, val outgoing: Place, val user: String, val sure: Boolean = true, val page: String? = null, val closed: Boolean = false)

object Finder {
    private fun known(d: String, at: String): Found? {
        fun some(i: String, o: String, port: Int = 465, page: String? = null, user: String = at) = Found(Place(i, 993, Safe.TLS), Place(o, port, if (port == 465) Safe.TLS else Safe.START), user, page = page)
        val first = d.substringBefore('.')
        return when {
            d == "gmail.com" || d == "googlemail.com" -> some("imap.gmail.com", "smtp.gmail.com", page = "https://myaccount.google.com/apppasswords")
            first in setOf("outlook", "hotmail", "live", "msn") -> Found(Place("outlook.office365.com", 993, Safe.TLS), Place("smtp-mail.outlook.com", 587, Safe.START), at, closed = true)
            first == "yahoo" || d == "ymail.com" || d == "rocketmail.com" -> some("imap.mail.yahoo.com", "smtp.mail.yahoo.com", page = "https://login.yahoo.com/account/security")
            d == "icloud.com" || d == "me.com" || d == "mac.com" -> some("imap.mail.me.com", "smtp.mail.me.com", 587, "https://account.apple.com")
            d == "aol.com" -> some("imap.aol.com", "smtp.aol.com", page = "https://login.aol.com/account/security")
            d == "fastmail.com" || d == "fastmail.fm" -> some("imap.fastmail.com", "smtp.fastmail.com", page = "https://app.fastmail.com/settings/security/apps")
            d == "gmx.com" || d == "gmx.us" -> some("imap.gmx.com", "mail.gmx.com", 587)
            first == "gmx" -> some("imap.gmx.net", "mail.gmx.net", 587)
            d == "web.de" -> some("imap.web.de", "smtp.web.de", 587)
            first == "zoho" || d == "zohomail.com" -> some("imap.zoho.com", "smtp.zoho.com")
            first == "yandex" || d == "ya.ru" -> some("imap.yandex.com", "smtp.yandex.com")
            d == "mail.ru" -> some("imap.mail.ru", "smtp.mail.ru")
            d == "qq.com" || d == "foxmail.com" -> some("imap.qq.com", "smtp.qq.com")
            d == "163.com" || d == "126.com" -> some("imap.$d", "smtp.$d")
            else -> null
        }
    }
    fun page(at: String) = known(at.substringAfter('@').lowercase(), at)?.page

    /**
     * Asks the provider, Thunderbird's list and the domain, then tries common server names. Not for the
     * main thread.
     */
    fun find(at: String): Found? {
        val d = at.substringAfter('@').lowercase()
        known(d, at)?.let { return it }
        ask("https://autoconfig.$d/mail/config-v1.1.xml", at)?.let { return it }
        ask("https://autoconfig.thunderbird.net/v1.1/$d", at)?.let { return it }
        val mx = names(d, 15).firstOrNull()?.first?.lowercase()
        if (mx != null) {
            if (mx.endsWith("google.com") || mx.endsWith("googlemail.com")) return known("gmail.com", at)
            if (mx.endsWith("outlook.com") || mx.endsWith("office365.com")) return known("outlook.com", at)
            val base = mx.split('.').let { it.takeLast(if (it.size > 2 && it[it.size - 2].length <= 3 && it.last().length == 2) 3 else 2).joinToString(".") }
            if (base != d) (known(base, at) ?: ask("https://autoconfig.thunderbird.net/v1.1/$base", at))?.let { return it }
        }
        val i = names("_imaps._tcp.$d", 33).firstOrNull()?.takeIf { it.first.isNotEmpty() }; val o = (names("_submissions._tcp.$d", 33).map { it to Safe.TLS } + names("_submission._tcp.$d", 33).map { it to Safe.START }).firstOrNull()
        if (i != null && o != null) return Found(Place(i.first, i.second, Safe.TLS), Place(o.first.first, o.first.second, o.second), at)
        fun first(names: List<String>, a: Int, b: Int) = names.flatMap { listOf(Place(it, a, Safe.TLS), Place(it, b, Safe.START)) }.let { l -> l.map { p -> CompletableFuture.supplyAsync { if (there(p)) p else null } }.firstNotNullOfOrNull { it.get() } }
        val own = listOf("mail.$d", d) + listOfNotNull(mx)
        val a = first(listOf("imap.$d") + own, 993, 143) ?: return null; val b = first(listOf("smtp.$d") + own, 465, 587) ?: return null
        return Found(a, b, at, false)
    }

    private fun there(p: Place): Boolean = try {
        Socket().use { s ->
            s.connect(InetSocketAddress(p.host, p.port), 5000); s.soTimeout = 5000
            if (p.safe == Safe.TLS) ((SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(s, p.host, p.port, true) as SSLSocket).use { t -> t.sslParameters = t.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }; t.startHandshake(); true }
            else s.getInputStream().read() in listOf('*'.code, '2'.code)
        }
    } catch (e: Exception) { false }

    /** The autoconfig request that mail apps use. Only the domain is sent, never the address. */
    private fun ask(url: String, at: String): Found? = try {
        val c = URL(url).openConnection() as HttpURLConnection; c.connectTimeout = 6000; c.readTimeout = 6000; c.setRequestProperty("User-Agent", "Mail")
        try { if (c.responseCode == 200) read(c.inputStream, at) else null } finally { c.disconnect() }
    } catch (e: Exception) { Log.i(TAG, "no settings there: ${e.javaClass.simpleName}"); null }
    fun read(s: java.io.InputStream, at: String): Found? {
        val x = Xml.newPullParser(); x.setInput(s, null); var a: Place? = null; var b: Place? = null; var user = at
        var kind = ""; var host = ""; var port = 0; var safe = ""; var name = ""; var tag = ""
        while (x.next() != XmlPullParser.END_DOCUMENT) when (x.eventType) {
            XmlPullParser.START_TAG -> { tag = x.name; if (tag == "incomingServer" || tag == "outgoingServer") { kind = x.getAttributeValue(null, "type").orEmpty(); host = ""; port = 0; safe = ""; name = "" } }
            XmlPullParser.TEXT -> { val t = x.text.trim(); if (t.isNotEmpty()) when (tag) { "hostname" -> host = t; "port" -> port = t.toIntOrNull() ?: 0; "socketType" -> safe = t; "username" -> name = t } }
            XmlPullParser.END_TAG -> {
                tag = ""; if (x.name != "incomingServer" && x.name != "outgoingServer") continue
                fun put(t: String) = t.replace("%EMAILADDRESS%", at).replace("%EMAILLOCALPART%", at.substringBefore('@')).replace("%EMAILDOMAIN%", at.substringAfter('@'))
                val how = when (safe) { "SSL" -> Safe.TLS; "STARTTLS" -> Safe.START; else -> null }
                if (how == null || host.isEmpty() || port !in 1..65535 || !Regex("[A-Za-z0-9.-]+").matches(put(host))) continue
                if (kind == "imap" && a == null) { a = Place(put(host), port, how); if (name.isNotEmpty()) user = put(name) } else if (kind == "smtp" && b == null) b = Place(put(host), port, how)
            }
        }
        return if (a != null && b != null) Found(a, b, user) else null
    }

    /** Looks up [d] in DNS and returns server names and ports, best first. */
    private fun names(d: String, type: Int): List<Pair<String, Int>> = try {
        val done = CompletableFuture<ByteArray>()
        DnsResolver.getInstance().rawQuery(null, d, DnsResolver.CLASS_IN, type, DnsResolver.FLAG_EMPTY, { it.run() }, CancellationSignal(), object : DnsResolver.Callback<ByteArray> {
            override fun onAnswer(a: ByteArray, code: Int) { done.complete(a) }
            override fun onError(e: DnsResolver.DnsException) { done.completeExceptionally(e) }
        })
        answers(done.get(6, TimeUnit.SECONDS), type)
    } catch (e: Exception) { emptyList() }
    fun answers(b: ByteArray, type: Int): List<Pair<String, Int>> {
        fun two(i: Int) = ((b[i].toInt() and 255) shl 8) or (b[i + 1].toInt() and 255)
        fun name(from: Int): Pair<String, Int> {
            val out = ArrayList<String>(); var i = from; var end = -1; var hops = 0
            while (true) { val n = b[i].toInt() and 255; if (n == 0) { if (end < 0) end = i + 1; break }; if (n and 0xC0 == 0xC0) { if (end < 0) end = i + 2; if (++hops > 20) break; i = two(i) and 0x3FFF; continue }; out += String(b, i + 1, n, Charsets.US_ASCII); i += n + 1 }
            return out.joinToString(".") to end
        }
        var i = 12; repeat(two(4)) { i = name(i).second + 4 }
        val out = ArrayList<Triple<Int, String, Int>>()
        repeat(two(6)) { i = name(i).second; val t = two(i); val n = two(i + 8); val at = i + 10; if (t == type) out += if (type == 33) Triple(two(at), name(at + 6).first, two(at + 4)) else Triple(two(at), name(at + 2).first, 0); i = at + n }
        return out.sortedBy { it.first }.map { it.second to it.third }
    }
}
