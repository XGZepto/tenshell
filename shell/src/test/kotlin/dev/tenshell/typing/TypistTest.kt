package dev.tenshell.typing

import android.view.KeyEvent.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TypistTest {
    private val field = StringBuilder(); private var made = ""; private val waiting = ArrayList<Pair<Long, Runnable>>(); private val learnt = ArrayList<String>(); private var tongue = 0; var ended = 0
    private val alted = mapOf('q' to '#', 'w' to '1', 'e' to '2', 'm' to '.', 'k' to '\'', 'n' to ',', 'b' to '!', 'v' to '?', 'a' to '*', 'x' to '8')
    private lateinit var t: Typist
    private val host = object : Typist.Host {
        override fun put(text: String, instead: Int) { field.setLength(field.length - instead); field.append(text) }
        override fun compose(text: String) { made = text }
        override fun press(code: Int) {}
        override fun guess(word: String, before: String?) { val better = mapOf("teh" to "the", "Teh" to "The")[word]; t.guessed(word, listOfNotNull(better, word, word + "s", word + "ing"), better) }
        override fun next(word: String) = if (word == "the") listOf("same", "first", "best") else emptyList()
        override fun picks(letters: String) = if (letters == "nihao") listOf(Pinyin.Pick("你好", 5), Pinyin.Pick("你", 2)) else if (letters == "hao") listOf(Pinyin.Pick("好", 3)) else emptyList()
        override fun learn(before: String?, word: String) { learnt += "${before ?: ""}>$word" }
        override fun forget(word: String) { learnt += "-$word" }
        override fun after(ms: Long, what: Runnable) { waiting += ms to what }
        override fun never(what: Runnable) { waiting.removeAll { it.second === what } }
        override fun changed() {}
        override fun language(done: Boolean) { if (done) ended++ else tongue++ }
    }
    private fun start(kind: Kind = Kind.WORDS, capitals: Boolean = false) { t = Typist(host); t.begin(kind, field.toString(), capitals, true, true) }
    private fun code(c: Char) = when (c) { in 'a'..'z' -> KEYCODE_A + (c - 'a'); ' ' -> KEYCODE_SPACE; else -> error("$c") }
    private fun key(code: Int, down: Boolean, again: Boolean = false): Boolean { val c = if (code in KEYCODE_A..KEYCODE_Z) 'a' + (code - KEYCODE_A) else if (code == KEYCODE_SPACE) ' ' else '\u0000'; val r = t.key(Key(code, down, c, alted[c] ?: c, again)); if (!r && down && code == KEYCODE_DEL && field.isNotEmpty()) field.setLength(field.length - 1); return r }
    private fun tap(vararg codes: Int) = codes.forEach { key(it, true); key(it, false) }
    private fun type(s: String) = s.forEach { tap(code(it)) }
    private fun time(ms: Long) = waiting.filter { it.first <= ms }.also { waiting.removeAll(it) }.forEach { it.second.run() }

    @Test fun aTypoGoesWithSpaceAndComesBackWithBackspace() {
        start(); type("teh"); assertEquals(listOf("the", "teh", "tehs"), t.words); assertEquals(0, t.lit); type(" "); assertEquals("the ", "$field"); assertEquals(listOf("same", "first", "best"), t.words)
        tap(KEYCODE_DEL); assertEquals("teh", "$field"); type(" "); assertEquals("teh ", "$field"); assertEquals(listOf(">the", "-the", ">teh"), learnt)
    }
    @Test fun shiftOnceTwiceAndNotAtAll() { start(); tap(KEYCODE_SHIFT_LEFT); type("ab"); tap(KEYCODE_SHIFT_LEFT, KEYCODE_SHIFT_LEFT); assertEquals(Hold.LOCKED, t.shift); type("cd"); tap(KEYCODE_SHIFT_LEFT); type("e"); assertEquals("AbCDe", "$field") }
    @Test fun shiftHeldIsNoTap() { start(); key(KEYCODE_SHIFT_LEFT, true); type("ab"); key(KEYCODE_SHIFT_LEFT, false); type("c"); assertEquals("ABc", "$field"); assertEquals(Hold.OFF, t.shift) }
    @Test fun altOnceAndLocked() { start(); tap(KEYCODE_ALT_LEFT); type("ww"); tap(KEYCODE_ALT_LEFT, KEYCODE_ALT_LEFT); type("we"); assertEquals("1w12", "$field") }
    @Test fun aSentenceBeginsWithACapital() { start(capitals = true); type("hi"); tap(KEYCODE_ALT_LEFT); type("m"); type(" so i"); assertEquals("Hi. So i", "$field") }
    @Test fun twoSpacesAreAFullStop() { start(capitals = true); type("done  go"); assertEquals("Done. Go", "$field") }
    @Test fun aHeldLetterIsACapitalThenItsAccents() {
        start(); key(KEYCODE_E, true); time(400); assertEquals("E", "$field"); time(900); assertEquals(listOf("é", "è", "ê", "ë", "É", "È", "Ê", "Ë"), t.accents); key(KEYCODE_E, false); assertTrue(t.accents.isNotEmpty())
        tap(KEYCODE_DPAD_RIGHT); tap(KEYCODE_DPAD_CENTER); assertEquals("è", "$field"); assertTrue(t.accents.isEmpty()); type("a"); assertEquals("èa", "$field")
    }
    @Test fun accentRows() { assertEquals(listOf(4, 4), Accents.rows(8).toList()); assertEquals(listOf(6, 7), Accents.rows(13).toList()); assertEquals(listOf(7), Accents.rows(7).toList()) }
    @Test fun theBarByTrackpad() {
        start(); type("walk"); assertFalse(key(KEYCODE_DPAD_LEFT, true)); assertTrue(key(KEYCODE_DPAD_DOWN, true)); assertTrue(t.inBar); tap(KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT, KEYCODE_DPAD_RIGHT); assertEquals(2, t.lit)
        tap(KEYCODE_DPAD_CENTER); assertEquals("walking ", "$field"); tap(KEYCODE_ALT_LEFT); type("m"); assertEquals("walking.", "$field")
    }
    @Test fun altAndSpaceMoveThePickAndSpaceTakesIt() { start(); type("walk"); key(KEYCODE_ALT_LEFT, true); type("  "); key(KEYCODE_ALT_LEFT, false); assertEquals(1, t.lit); assertEquals(Hold.OFF, t.alt); type(" "); assertEquals("walks ", "$field") }
    @Test fun theSymPage() {
        start(); tap(KEYCODE_ALT_RIGHT); assertEquals(1, t.page); key(KEYCODE_C, true); assertEquals('c', t.pressed); assertEquals("", "$field"); key(KEYCODE_C, false); assertEquals("£", "$field"); assertEquals(0, t.page)
        tap(KEYCODE_ALT_RIGHT, KEYCODE_ALT_RIGHT); assertEquals(2, t.page); type("p"); assertEquals("£@", "$field"); repeat(7) { tap(KEYCODE_ALT_RIGHT) }; assertEquals(0, t.page)
        key(KEYCODE_ALT_RIGHT, true); type("qw"); assertEquals(1, t.page); key(KEYCODE_ALT_RIGHT, false); assertEquals(0, t.page); assertEquals("£@~`", "$field")
    }
    @Test fun figuresNeedNoAlt() { start(Kind.DIAL); type("wex"); assertEquals("128", "$field") }
    @Test fun aPasswordIsLeftAlone() { start(Kind.LETTERS, capitals = false); type("teh "); assertEquals("teh ", "$field"); assertTrue(t.words.isEmpty()); assertTrue(learnt.isEmpty()) }
    @Test fun noFieldNoKeys() { start(Kind.NONE); assertFalse(key(KEYCODE_A, true)); assertFalse(key(KEYCODE_SHIFT_LEFT, true)) }
    @Test fun signsCorrectTheWordToo() { start(); type("teh"); tap(KEYCODE_ALT_LEFT); type("n"); assertEquals("the,", "$field") }
    @Test fun chinese() { start(); t.language = "zh"; type("nihao"); assertEquals("nihao", made); tap(KEYCODE_DPAD_RIGHT); type(" "); assertEquals("你", "$field"); assertEquals("hao", made); type(" "); assertEquals("你好", "$field"); assertEquals("", made) }
    @Test fun emoji() { start(); repeat(3) { tap(KEYCODE_ALT_RIGHT) }; type("q"); assertEquals("😀", "$field"); assertEquals(0, t.page); repeat(5) { tap(KEYCODE_ALT_RIGHT) }; type("z"); assertEquals("😀❤️", "$field") }
    @Test fun languageByAltAndEnter() { start(); key(KEYCODE_ALT_LEFT, true); tap(KEYCODE_ENTER, KEYCODE_ENTER); key(KEYCODE_ALT_LEFT, false); assertEquals(2, tongue); assertEquals(Hold.OFF, t.alt) }
    /** The field closes while Alt is held. Releasing Alt then does nothing in the next field. */
    @Test fun languageLeftBehind() { start(); key(KEYCODE_ALT_LEFT, true); tap(KEYCODE_ENTER); start(); key(KEYCODE_ALT_LEFT, false); assertEquals(1, tongue); assertEquals(0, ended); assertEquals(Hold.OFF, t.alt) }
}
