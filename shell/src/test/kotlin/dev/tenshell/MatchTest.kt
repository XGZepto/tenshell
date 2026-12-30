package dev.tenshell

import dev.tenshell.people.Match
import dev.tenshell.people.Number
import dev.tenshell.people.Person
import dev.tenshell.people.Typed
import dev.tenshell.people.find
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchTest {
    private val anna = Person(1, "Anna Lind", null, false, "", listOf(Number("+852 5550 1010", 2, "Mobile"), Number("5550199", 4, "Fax")))
    private val carl = Person(2, "Carl-Åke Berg", null, false, "", listOf(Number("555 0102", 2, "Mobile")))
    private val all = listOf(anna, carl)
    private fun type(vararg keys: Pair<Char, Char?>) = Typed().apply { keys.forEach { (c, d) -> key(c, d) } }

    @Test fun numbersWithAndWithoutTheirCountry() {
        assertTrue(Match.same("+852 912345678", "912345678")); assertFalse(Match.same("5550101", "5550102")); assertFalse(Match.same("", ""))
    }
    @Test fun lettersThatAreDigitsDialUntilOneIsNot() {
        val t = type('w' to '1', 'e' to '2'); assertEquals("12", t.number); assertFalse(t.name)
        t.key('n', null); assertTrue(t.name); assertEquals("", t.number); assertEquals("wen", t.keyed)
        t.back(); assertFalse(t.name); assertEquals("12", t.number)
    }
    @Test fun keysGoOnFromANumberAlreadyThere() {
        val t = Typed(); t.add("55"); t.key('w', '1'); assertEquals("551", t.number); t.back(); assertEquals("55", t.number); t.back(); assertEquals("5", t.number)
    }
    @Test fun namesByLetters() {
        assertEquals(listOf(1L), find(all, type('l' to null, 'i' to null), { it }).map { it.who.id })
        assertEquals(5..6, Match.letters("Anna Lind", "li")); assertEquals(5..6, Match.letters("Carl-Åke", "ak")); assertNull(Match.letters("Anna", "nn"))
    }
    @Test fun digitsFindNumbersAndNamesOnThoseKeys() {
        val t = Typed(); t.add("2662")
        assertEquals(listOf(1L), find(all, t, { it }).map { it.who.id })
        t.set("0102"); assertEquals(listOf(2L), find(all, t, { it }).map { it.who.id })
        assertEquals(4..7, Match.number("555 0102", "0102"))
        t.set("0199"); assertTrue(find(all, t, { it }).isEmpty())
    }
}
