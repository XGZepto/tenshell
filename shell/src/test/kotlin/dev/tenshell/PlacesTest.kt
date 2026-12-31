package dev.tenshell

import dev.tenshell.home.Places
import org.junit.Assert.assertEquals
import org.junit.Test

class PlacesTest {
    private fun put(from: Int, page: Int, before: Int, size: Int = 32) = Places.moved((0 until size).toList(), from, Places.to(from, page, before, size))

    @Test fun nearestGap() {
        assertEquals(0, Places.gap(30f, 121f, 15).before); assertEquals(5, Places.gap(690f, 121f, 15).before)
        assertEquals(8, Places.gap(Places.x(7) + 60f, Places.y(7), 15).before); assertEquals(15, Places.gap(700f, 700f, 15).before)
        val end = Places.gap(600f, 600f, 2); assertEquals(2, end.before); assertEquals(292.5f, end.x, .1f); assertEquals(66f, end.y, .1f)
        assertEquals(0, Places.gap(300f, 300f, 0).before)
    }
    @Test fun putDown() {
        assertEquals(listOf(1, 2, 0, 3), put(0, 0, 3, 4)); assertEquals(listOf(3, 0, 1, 2), put(3, 0, 0, 4))
        assertEquals((0 until 4).toList(), put(2, 0, 2, 4)); assertEquals((0 until 4).toList(), put(2, 0, 3, 4))
        for (from in 0 until 32) for (page in 0..2) for (b in 0..(if (page == 2) 2 else 15)) { val l = put(from, page, b); assertEquals(32, l.toSet().size); assertEquals(page, l.indexOf(from) / 15) }
    }
    @Test fun order() {
        fun s(order: List<String>) = Places.sorted(listOf("Maps", "clock", "Zed", "Notes"), order, { it }, { it })
        assertEquals(listOf("clock", "Maps", "Notes", "Zed"), s(emptyList())); assertEquals(listOf("Zed", "Maps", "clock", "Notes"), s(listOf("Zed", "gone", "Maps")))
    }
    @Test fun pulse() { assertEquals(0f, Places.pulse(0), .01f); assertEquals(1f, Places.pulse(600), .01f); assertEquals(0f, Places.pulse(1170), .01f) }
}
