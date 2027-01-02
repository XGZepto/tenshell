package dev.tenshell.mail

import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlin.test.assertFalse
import org.junit.Test

class WireTest {
    /** A server that greets, and then says nothing more. */
    @Test fun aDeadConnectionCanBeClosed() {
        ServerSocket(0).use { s ->
            thread(isDaemon = true) { try { s.accept().run { getOutputStream().write("* OK [CAPABILITY IMAP4rev1 AUTH=PLAIN] ready\r\n".toByteArray()); getInputStream().readBytes() } } catch (e: Exception) {} }
            val at = Place("localhost", s.localPort, Safe.NONE); val w = Wire("zoe@made.test", "test", at, at, true)
            val waits = thread(isDaemon = true) { try { w.check() } catch (e: Exception) {} }
            Thread.sleep(500); val ends = thread(isDaemon = true) { w.close() }
            ends.join(2000); waits.join(2000); assertFalse(ends.isAlive, "closing waits for the server"); assertFalse(waits.isAlive, "the waiting thread is not released")
        }
    }
}
