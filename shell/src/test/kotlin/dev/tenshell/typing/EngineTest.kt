package dev.tenshell.typing

import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private fun data(name: String) = RandomAccessFile("src/main/assets/words/$name.words", "r").channel.let { it.map(FileChannel.MapMode.READ_ONLY, 0, it.size()) }

class EngineTest {
    private val e = Engine(Lexicon(data("en")))
    private fun left(typed: String, before: String? = null) = e.suggest(typed, before).correction ?: typed

    @Test fun typosBecomeTheirWordsAndWordsStay() {
        val cases = ("teh the, thw the, hte the, dont don't, im I'm, i I, recieve receive, becuase because, waht what, yuo you, adn and, tomorow tomorrow, realy really, goign going, thnaks thanks, plese please, its its, " +
            "were were, well well, colour colour, Dublin Dublin, asdf asdf, ok ok, Teh The, TEH THE, aboit about, somthing something, whwre where, hpw how, Marathon Marathon, gonna gonna").split(", ").map { it.split(" ") }
        assertEquals(emptyList(), cases.filter { left(it[0]) != it[1] }.map { "${it[0]} -> ${left(it[0])}, wanted ${it[1]}" })
    }
    @Test fun whatIsUnclearIsOffered() { assertEquals(null, e.suggest("helo", null).correction); assertTrue("hello" in e.suggest("helo", null).words); assertTrue("weird" in e.suggest("wierd", null).words) }
    @Test fun whatIsBegunIsFinished() { assertTrue("tomorrow" in e.suggest("tomo", "see").words); assertTrue(e.suggest("th", null).words.contains("the")) }
    @Test fun wordsFollow() { assertTrue(e.next("thank").contains("you"), "${e.next("thank")}") }
    @Test fun aNewWordIsLearntAtItsSecondTime() {
        val h = History("", e.lex); val e = Engine(e.lex, h); h.learn(null, "tenshellish"); assertTrue("tenshellish" !in e.suggest("tenshel", null).words)
        h.learn(null, "tenshellish"); assertTrue("tenshellish" in e.suggest("tenshel", null).words); assertEquals(null, e.suggest("tenshellish", null).correction)
        val again = Engine(e.lex, History(h.toString(), e.lex)); assertTrue("tenshellish" in again.suggest("tenshel", null).words)
    }
    @Test fun otherLanguages() { for ((l, t, w) in listOf(Triple("fr", "etre", "être"), Triple("de", "fuer", "für"), Triple("de", "strasse", "Straße"), Triple("de", "gross", "groß"), Triple("fr", "coeur", "cœur"), Triple("es", "manana", "mañana"))) { val g = Engine(Lexicon(data(l))).suggest(t, null); assertTrue(w in g.words, "$l $t ${g.words}") } }
    @Test fun quick() {
        val words = "the quick brown fox jumps over because tomorrow something keyboard".split(" "); for (w in words) e.suggest(w, null)
        val t = System.nanoTime(); repeat(10) { for (w in words) for (n in 1..w.length) e.suggest(w.take(n), null) }
        println("a letter: ${(System.nanoTime() - t) / 1e6 / 10 / words.sumOf { it.length }} ms")
    }
    @Test fun chinese() {
        val p = Pinyin(data("zh")); assertEquals("你好", p.picks("nihao")[0].text); assertEquals(5, p.picks("nihao")[0].letters)
        assertTrue(p.picks("nihao").any { it.text == "你" && it.letters == 2 }); assertEquals("中国", p.picks("zhongg")[0].text)
        val x = p.picks("xian").map { it.text }; assertTrue("先" in x && "西安" in x)
    }
}
