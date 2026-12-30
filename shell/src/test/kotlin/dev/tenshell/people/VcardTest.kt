package dev.tenshell.people

import org.junit.Assert.assertEquals
import org.junit.Test

class VcardTest {
    @Test fun three() {
        val g = Vcard.parse("BEGIN:VCARD\r\nVERSION:3.0\r\nN:Lind;Oskar;;;\r\nFN:Oskar Lind\r\nORG:Nord\\, Lind;Sales\r\nTEL;TYPE=CELL:+1 555 0101\r\nTEL;TYPE=WORK,FAX:555 0102\r\nEMAIL;TYPE=WORK:o@example.com\r\nNOTE:one\\ntwo long\r\n  line\r\nBDAY:19800314\r\nEND:VCARD\r\nBEGIN:VCARD\r\nN:Berg;Anna\r\nEND:VCARD\r\n")
        assertEquals(2, g.size); assertEquals("Oskar Lind", g[0].name); assertEquals("Nord, Lind", g[0].company)
        assertEquals(listOf("+1 555 0101" to 2, "555 0102" to 4), g[0].numbers); assertEquals("o@example.com" to 2, g[0].mails[0])
        assertEquals("one\ntwo long line", g[0].note); assertEquals("1980-03-14", g[0].days[0].first.toString()); assertEquals("Anna Berg", g[1].name)
    }
    @Test fun old() {
        val g = Vcard.parse("BEGIN:VCARD\nVERSION:2.1\nN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:M=C3=BCller;J=C3=B6rg;;;\nTEL;HOME:123\nEND:VCARD\n")
        assertEquals("Jörg Müller", g[0].name); assertEquals("Müller", g[0].last); assertEquals("Jörg", g[0].first); assertEquals(1, g[0].numbers[0].second)
    }
}
