package dev.tenshell.mail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.util.Base64
import java.util.Collections
import javax.mail.AuthenticationFailedException
import kotlin.concurrent.thread

/** A mailbox that signs in with a token instead of a password. */
class KeyTest {
    private val said = Collections.synchronizedList(ArrayList<String>())
    /** A test server that accepts only the token [good]. */
    private fun server(good: String, imap: Boolean) = ServerSocket(0).also { s ->
        thread(isDaemon = true) {
            while (true) { val c = try { s.accept() } catch (e: Exception) { return@thread }; thread(isDaemon = true) {
                val i = c.getInputStream().bufferedReader(); val o = c.getOutputStream()
                fun put(l: String) { o.write("$l\r\n".toByteArray()); o.flush() }
                fun right(b: String): Boolean { val t = String(Base64.getDecoder().decode(b)); said += t; return t == "user=a@gmail.com\u0001auth=Bearer $good\u0001\u0001" }
                put(if (imap) "* OK [CAPABILITY IMAP4rev1 SASL-IR AUTH=XOAUTH2 AUTH=PLAIN] hello" else "220 hello")
                while (true) {
                    val l = i.readLine() ?: break; val w = l.split(' ')
                    if (imap) when (w[1].uppercase()) {
                        "AUTHENTICATE" -> { val k = w.getOrNull(3) ?: run { put("+ "); i.readLine() }; if (right(k)) put("${w[0]} OK in") else { put("+ e30="); i.readLine(); put("${w[0]} NO bad") } }
                        "CAPABILITY" -> { put("* CAPABILITY IMAP4rev1 SASL-IR AUTH=XOAUTH2"); put("${w[0]} OK") }
                        "LOGOUT" -> { put("* BYE"); put("${w[0]} OK"); break }
                        else -> put("${w[0]} OK")
                    } else when (w[0].uppercase()) {
                        "EHLO" -> { put("250-hi"); put("250 AUTH XOAUTH2 PLAIN") }
                        "AUTH" -> { val k = w.getOrNull(2) ?: run { put("334 "); i.readLine() }; if (right(k)) put("235 in") else { put("334 e30="); i.readLine(); put("535 bad") } }
                        "QUIT" -> { put("221 bye"); break }
                        else -> put("250 ok")
                    }
                }
                c.close()
            } }
        }
    }
    private fun at(s: ServerSocket) = Place("localhost", s.localPort, Safe.NONE)

    @Test fun `a key opens both`() {
        val i = server("one", true); val o = server("one", false); val asked = ArrayList<String?>()
        Wire("a@gmail.com", "", at(i), at(o)) { asked += it; "one" }.use { it.check() }
        assertEquals(listOf<String?>(null), asked); assertEquals(2, said.size); i.close(); o.close()
    }
    @Test fun `one that ran out is changed for a new one`() {
        val i = server("two", true); val o = server("two", false); val asked = ArrayList<String?>()
        Wire("a@gmail.com", "", at(i), at(o)) { asked += it; if (it == null) "one" else "two" }.use { it.check() }
        assertEquals(listOf(null, "one"), asked); i.close(); o.close()
    }
    @Test fun `a key that is never right is a password that is needed`() {
        val i = server("two", true); val o = server("two", false); var no: Exception? = null
        try { Wire("a@gmail.com", "", at(i), at(o)) { "one" }.use { it.check() } } catch (e: Exception) { no = e }
        assertTrue("$no", no is AuthenticationFailedException); assertEquals("Password Required", Wire.why(no!!)); i.close(); o.close()
    }
}
