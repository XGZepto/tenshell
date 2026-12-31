package dev.tenshell.typing

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The parts of a file of tools/words.py, read where they lie. */
class Packed(data: ByteBuffer) {
    private val all: ByteBuffer = data.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    private val at = IntArray(all.getInt(0)) { all.getInt(4 + 4 * it) }
    fun int(part: Int, n: Int) = all.getInt(at[part] + 4 * n)
    fun byte(part: Int, n: Int) = all.get(at[part] + n).toInt() and 255
    fun size(part: Int) = at[part + 1] - at[part]
    /** The nth of a run of words, where each begins being in the part before. */
    fun word(part: Int, n: Int): String {
        val from = int(part - 1, n); val b = ByteArray(int(part - 1, n + 1) - from)
        for (i in b.indices) b[i] = all.get(at[part] + from + i)
        return String(b, Charsets.UTF_8)
    }
    /** Its letters into [out]; how many. Two bytes at most each, which is all a folded word has. */
    fun letters(part: Int, n: Int, out: CharArray): Int {
        var i = at[part] + int(part - 1, n); val end = at[part] + int(part - 1, n + 1); var k = 0
        while (i < end && k < out.size) {
            val b = all.get(i).toInt() and 255
            if (b < 0x80) { out[k++] = b.toChar(); i++ }
            else if (b < 0xE0) { out[k++] = (((b and 0x1F) shl 6) or (all.get(i + 1).toInt() and 0x3F)).toChar(); i += 2 }
            else { out[k++] = (((b and 0x0F) shl 12) or ((all.get(i + 1).toInt() and 0x3F) shl 6) or (all.get(i + 2).toInt() and 0x3F)).toChar(); i += 3 }
        }
        return k
    }
    /** Where [key] stands among them against the nth: as its bytes sort; 0 too when the nth only begins with it and [begins]. */
    fun compare(part: Int, n: Int, key: ByteArray, begins: Boolean): Int {
        val from = at[part] + int(part - 1, n); val len = at[part] + int(part - 1, n + 1) - from
        for (i in key.indices) {
            if (i >= len) return -1
            val d = (all.get(from + i).toInt() and 255) - (key[i].toInt() and 255)
            if (d != 0) return d
        }
        return if (len > key.size && !begins) 1 else 0
    }
}

/** The form words are matched in: small, without accents, apostrophes or hyphens; "dont" finds "don't". */
object Fold {
    private val table = HashMap<Char, Char>().apply {
        for ((to, them) in mapOf('a' to "àáâãäåāăą", 'c' to "çćčĉ", 'd' to "ďđð", 'e' to "èéêëēėęě", 'g' to "ğģ", 'i' to "ìíîïīįı", 'k' to "ķ", 'l' to "łľļĺ", 'n' to "ñńňņ",
            'o' to "òóôõöøōő", 'r' to "řŕ", 's' to "śšşș", 't' to "ťţțþ", 'u' to "ùúûüūůűų", 'y' to "ýÿ", 'z' to "źżž")) for (c in them) put(c, to)
    }
    fun fold(word: String) = buildString(word.length) { for (c in word) { val s = c.lowercaseChar(); if (s !in "'’-.") when (s) { 'ß' -> append("ss"); 'œ' -> append("oe"); 'æ' -> append("ae"); else -> append(table[s] ?: s) } } }
}

/** A language's words, how common each is, and what tends to follow it. */
class Lexicon(data: ByteBuffer) {
    private val p = Packed(data)
    val size = p.size(4).let { p.size(0) / 4 - 1 }
    private val runs = HashMap<Int, IntArray>().apply {
        for (n in 0 until p.size(8) / 16) put(p.int(8, 4 * n) shl 8 or p.int(8, 4 * n + 1), intArrayOf(p.int(8, 4 * n + 2), p.int(8, 4 * n + 3)))
    }

    fun word(id: Int) = p.word(3, id)
    fun folded(id: Int) = p.word(1, id)
    fun letters(id: Int, out: CharArray) = p.letters(1, id, out)
    fun length(id: Int) = p.byte(4, id)
    fun freq(id: Int) = p.byte(5, id)
    fun offensive(id: Int) = p.byte(6, id) != 0

    private fun edge(key: ByteArray, begins: Boolean, over: Boolean): Int {
        var a = 0; var b = size
        while (a < b) { val m = (a + b) / 2; val c = p.compare(1, m, key, begins); if (c < 0 || over && c == 0) a = m + 1 else b = m }
        return a
    }
    /** The words whose folded form begins so, or is it. */
    fun prefix(folded: String): IntRange { val k = folded.toByteArray(); return edge(k, true, false) until edge(k, true, true) }
    fun find(folded: String): IntRange { val k = folded.toByteArray(); return edge(k, false, false) until edge(k, false, true) }

    /** [word] as it has it: its own entry, or the commonest one it folds to; -1. */
    fun lookup(word: String): Int {
        val ids = find(Fold.fold(word)); if (ids.isEmpty()) return -1
        var like = -1
        for (id in ids) { val w = word(id); if (w == word) return id; if (like < 0 && w.equals(word, true)) like = id }
        return if (like >= 0) like else ids.first
    }

    fun starting(first: Char, letters: Int, each: (Int) -> Unit) {
        val r = runs[first.code shl 8 or letters] ?: return
        for (i in r[0] until r[0] + r[1]) each(p.int(7, i))
    }
    /** What usually follows, the likeliest first. */
    fun next(id: Int) = IntArray(p.int(9, id + 1) - p.int(9, id)).also { for (i in it.indices) it[i] = p.int(10, p.int(9, id) + i) }
}
