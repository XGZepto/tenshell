package dev.tenshell.mail

import java.io.ByteArrayOutputStream
import java.net.Socket
import java.util.Properties
import javax.mail.Flags
import javax.mail.Session
import javax.mail.internet.MimeMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Assume.assumeTrue

class MimeTest {
    private fun read(s: String) = MimeMessage(Session.getInstance(Properties()), s.trimIndent().replace("\n", "\r\n").toByteArray().inputStream())
    private fun again(m: MimeMessage) = MimeMessage(Session.getInstance(Properties()), ByteArrayOutputStream().also { m.writeTo(it) }.toByteArray().inputStream())
    private fun text(m: MimeMessage, h: Head) = h.texts.joinToString("\n") { Mime.words(Mime.part(m, it.path)) }

    @Test fun aLetterComesBackAsItWasWritten() {
        val l = Mime.Letter(Whose("Zoë Hart", "zoe@made.test"), listOf(Whose("Oskar, Lind", "oskar@made.test"), Whose("", "b@made.test")), listOf(Whose("Mira", "mira@made.test")), listOf(Whose("", "secret@made.test")),
            "Grüße – 日本", "Line one\n\nLine “two”\n.\n", files = listOf(Mime.Sent("Räume.pdf", "application/pdf", null) { byteArrayOf(1, 2, 3).inputStream() }), answers = "<a@b>", refs = listOf("<r@b>", "<a@b>"), rank = 1, time = 1_700_000_000_000)
        val m = again(Mime.write(l)); val h = Mime.head(m, 7)
        assertEquals("Grüße – 日本", h.subject); assertEquals("Zoë Hart", h.who.name); assertEquals(listOf("Oskar, Lind", ""), h.to.map { it.name }); assertEquals("oskar@made.test", h.to[0].at); assertEquals("secret@made.test", h.bcc[0].at)
        assertEquals("<r@b>", h.thread); assertEquals(l.mid, h.mid); assertEquals(1, h.rank); assertEquals(1_700_000_000_000, h.time)
        assertEquals("Line one\n\nLine “two”\n.\n", text(m, h).replace("\r\n", "\n")); assertEquals("Räume.pdf", h.pieces.single().name)
        assertEquals(listOf<Byte>(1, 2, 3), Mime.part(m, h.pieces[0].path).inputStream.readBytes().toList())
    }
    @Test fun aWrittenLookKeepsItsPictures() {
        val m = again(Mime.write(Mime.Letter(Whose("", "a@b.test"), listOf(Whose("", "c@d.test")), emptyList(), emptyList(), "x", "hi", "<p>hi<img src=\"cid:one\"></p>", listOf(Mime.Sent("p.png", "image/png", "one") { byteArrayOf(9).inputStream() }, Mime.Sent("f.txt", "text/plain", null) { "f".byteInputStream() }))))
        val h = Mime.head(m, 1); assertEquals("text/html", h.texts.single().type); assertEquals(listOf("p.png" to "one", "f.txt" to null), h.pieces.map { it.name to it.cid }); assertTrue("cid:one" in text(m, h))
    }
    @Test fun shortPlainLetter() { val m = again(Mime.write(Mime.Letter(Whose("", "a@b.test"), listOf(Whose("", "c@d.test")), emptyList(), emptyList(), "x", "hé"))); assertEquals("hé", text(m, Mime.head(m, 1))) }
    @Test fun oldAlphabets() {
        val m = MimeMessage(Session.getInstance(Properties()), "From: =?iso-8859-1?Q?J=FCrg?= <j@x.de>\r\nSubject: =?windows-1252?Q?=80_5?=\r\nContent-Type: text/plain; charset=iso-8859-1\r\nContent-Transfer-Encoding: 8bit\r\n\r\nSch\u00f6n".toByteArray(Charsets.ISO_8859_1).inputStream())
        val h = Mime.head(m, 1); assertEquals("Jürg", h.who.name); assertEquals("€ 5", h.subject); assertEquals("Schön", text(m, h))
    }
    @Test fun brokenLettersDoNotBreakUs() {
        val h = Mime.head(read("""
            From: nobody
            To: undisclosed-recipients:;
            Content-Type: multipart/mixed

            nothing here"""), 3)
        assertEquals("", h.subject); assertTrue(h.to.isEmpty()); assertEquals("<3.0@none>", h.mid)
    }
    @Test fun inviteAndSignatures() {
        val h = Mime.head(read("""
            From: a@b.test
            Content-Type: multipart/mixed; boundary=X

            --X
            Content-Type: multipart/alternative; boundary=Y

            --Y
            Content-Type: text/plain

            plain
            --Y
            Content-Type: text/html

            <b>look</b>
            --Y
            Content-Type: text/calendar; method=REQUEST

            BEGIN:VCALENDAR
            --Y--
            --X
            Content-Type: application/pgp-signature; name=s.asc

            x
            --X--"""), 1)
        assertEquals("text/html", h.texts.single().type); assertEquals(listOf("Invitation.ics"), h.pieces.map { it.name })
    }
    @Test fun wordsOfALook() {
        assertEquals("Hello & you\n\n- one\n- two\nBye…", Mime.plain("<html><head><style>p{}</style></head><body><p>Hello &amp;\n you</p><ul><li>one</li><li>two</li></ul>Bye&hellip;<script>no()</script></body></html>").replace("\n\nBye", "\nBye"))
        assertEquals("a 'b' 😀", Mime.plain("a &#39;b&#x27; &#128512;"))
    }
    @Test fun nothingRuns() {
        val s = Mime.inner("<html><head><base href='x'><style>b{}</style></head><body bgcolor=#ff0000 style=\"margin:0\"><script>alert(1)</script><iframe src=x></iframe><form action=y><b>ok</b></form></body></html>")
        for (bad in listOf("script", "iframe", "form", "base", "<body")) assertFalse(bad in s, bad); assertTrue("<b>ok</b>" in s && "b{}" in s && "background-color:#ff0000" in s)
    }
    @Test fun linksInPlainWords() {
        val s = Mime.html("See https://a.test/x?y=1&z=2. Or <me@b.test>, www.c.test!"); assertTrue("href=\"https://a.test/x?y=1&amp;z=2\"" in s, s); assertTrue("mailto:me@b.test" in s); assertTrue("https://www.c.test\"" in s); assertTrue("&lt;<a" in s)
    }
    @Test fun whatReachesOut() { assertTrue(Mime.reaches("<img src=\"https://x/y.png\">")); assertTrue(Mime.reaches("<td background='//x/y'>")); assertFalse(Mime.reaches("<img src=\"cid:a\"><a href=\"https://x\">")) }
    @Test fun addressesByHand() { assertEquals("Ann", Whose.written("Ann <ann@x.org>")?.name); assertEquals("ann@x.org", Whose.written("ann@x.org")?.at); assertEquals(null, Whose.written("ann")); assertEquals(null, Whose.written("ann@x")) }

    // ---- with the made-up server on this machine, where it runs

    private fun wire(to: Int = 3143, safe: Safe = Safe.NONE, secret: String = "test") = Wire("zoe@made.test", secret, Place("localhost", to, safe), Place("localhost", 3025, Safe.NONE))
    private fun there() = assumeTrue(try { Socket("127.0.0.1", 3143).close(); true } catch (e: Exception) { false })

    @Test fun thereAndBack() {
        there(); wire().use { w ->
            w.check(); w.make("Sent"); w.make("Trash"); assertEquals(setOf(Role.INBOX, Role.SENT, Role.TRASH, Role.DRAFTS, Role.JUNK), w.shelves().map { it.role }.toSet() - Role.ANY)
            val l = Mime.Letter(Whose("Zoe", "zoe@made.test"), listOf(Whose("", "zoe@made.test")), emptyList(), listOf(Whose("", "oskar@made.test")), "There ${System.nanoTime()}", "words", files = listOf(Mime.Sent("a.bin", "application/octet-stream", null) { ByteArray(70000) { it.toByte() }.inputStream() }))
            w.send(Mime.write(l)); val uid = w.list("INBOX", 0, 50).keys.max(); val h = w.heads("INBOX", listOf(uid)).single()
            assertEquals(l.subject, h.subject); assertTrue(h.bcc.isEmpty()); assertFalse(h.seen); assertEquals("a.bin", h.pieces.single().name)
            val m = w.find("INBOX", uid)!!; assertEquals("words", Mime.words(Mime.part(m, h.texts[0].path)).trim()); assertEquals(70000, Mime.part(m, h.pieces[0].path).inputStream.readBytes().size)
            assertFalse(w.list("INBOX", 0, 50)[uid]!!.seen, "looking does not mark it read")
            w.mark("INBOX", listOf(uid), Flags(Flags.Flag.SEEN), true); assertTrue(w.list("INBOX", 0, 50)[uid]!!.seen); assertTrue(uid in w.search("INBOX", l.subject, 10))
            w.move("INBOX", listOf(uid), "Trash"); assertFalse(uid in w.list("INBOX", 0, 50)); val t = w.list("Trash", 0, 50).keys.max(); w.erase("Trash", listOf(t)); assertFalse(t in w.list("Trash", 0, 50))
        }
    }
    @Test fun wrongPassword() { there(); assertEquals("Password Required", Wire.why(assertFailsWith<Exception> { wire(secret = "no").check() })) }
    @Test fun aCertificateNobodyVouchesFor() { there(); assertEquals("Server Not Trusted", Wire.why(assertFailsWith<Exception> { wire(3993, Safe.TLS).check() })) }
    @Test fun noPlainTalkWhereItShouldBeSafe() { there(); assertFailsWith<Exception> { wire(3143, Safe.START).check() } }
}
