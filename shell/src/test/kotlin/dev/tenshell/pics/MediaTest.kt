package dev.tenshell.pics

import org.junit.Assert.assertEquals
import org.junit.Test

class MediaTest {
    @Test fun `four quarter turns bring a picture back`() { for (o in 1..8) assertEquals(o, (1..4).fold(o) { a, _ -> turned(a) }) }
    @Test fun `a picture without orientation is turned to the right`() { assertEquals(6, turned(0)); assertEquals(6, turned(1)) }
}
