package dev.tenshell

import dev.tenshell.system.Swipe
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SwipeTest {
    /** The inset on each side as recorded on the Classic, mapping px into the screen to px of inset. */
    @Test fun followsTheRecording() {
        for ((into, inset) in listOf(123 to 18, 148 to 45, 167 to 63, 207 to 93, 247 to 115, 288 to 129)) {
            val size = Swipe.size(Swipe.lift(720f - 104f, 720f - into))
            assertTrue(abs((720 - size) / 2 - inset) <= 3, "$into px in: ${(720 - size) / 2}, not $inset")
        }
    }

    @Test fun lettingGo() {
        assertEquals(Swipe.End.BACK, Swipe.release(.5f, .7f))
        assertEquals(Swipe.End.HOME, Swipe.release(.5f, 1.3f))
        assertEquals(Swipe.End.HOME, Swipe.release(.9f, 0f))
        assertEquals(Swipe.End.BACK, Swipe.release(.9f, -.8f))
    }
}
