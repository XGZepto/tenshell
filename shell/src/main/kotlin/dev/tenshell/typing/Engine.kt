package dev.tenshell.typing

import kotlin.math.ln

/** What one types: how often each word and each pair, so that the bar knows their words and phrases. */
class History(text: String = "", private val lex: Lexicon) {
    private val words = HashMap<String, Int>()
    private val pairs = HashMap<String, HashMap<String, Int>>()
    /** Words the language does not have, as typed, with their folded letters. */
    val extra = ArrayList<Pair<String, CharArray>>()
    var fresh = false; private set

    init {
        for (l in text.lineSequence()) { val f = l.split('\t'); if (f.size == 3 && f[0] == "w") words[f[1]] = f[2].toIntOrNull() ?: 0 else if (f.size == 4 && f[0] == "p") pairs.getOrPut(f[1]) { HashMap() }[f[2]] = f[3].toIntOrNull() ?: 0 }
        for ((w, n) in words) if (n >= NEW && lex.find(Fold.fold(w)).isEmpty()) extra += w to Fold.fold(w).toCharArray()
    }
    override fun toString() = buildString { fresh = false; for ((w, n) in words) append("w\t$w\t$n\n"); for ((a, m) in pairs) for ((b, n) in m) append("p\t$a\t$b\t$n\n") }

    /** As the language spells it, so that "The" and "the" count together; else as typed. */
    fun key(word: String): String { val id = lex.lookup(word); return if (id >= 0) lex.word(id).takeIf { it.equals(word, true) } ?: word else word }
    fun learn(before: String?, word: String) {
        val k = key(word); val n = (words[k] ?: 0) + 1; words[k] = n; fresh = true
        if (n == NEW && lex.find(Fold.fold(word)).isEmpty()) extra += k to Fold.fold(word).toCharArray()
        if (before != null) pairs.getOrPut(key(before)) { HashMap() }.merge(k, 1, Int::plus)
    }
    /** Not wanted after all. */
    fun forget(word: String) { val k = key(word); words.remove(k); extra.removeAll { it.first == k }; pairs.values.forEach { it.remove(k) }; fresh = true }
    fun count(key: String) = words[key] ?: 0
    fun after(key: String): Map<String, Int> = pairs[key] ?: emptyMap()
    fun knows(word: String) = count(word) >= NEW
    /** Typed so often a new word is one: a typo left standing once is not. */
    private companion object { const val NEW = 2 }
}

/** The words the keys pressed could be, weighed by how common each is, what came before it and what one types. */
class Engine(val lex: Lexicon, val history: History = History("", lex)) {
    /** [words]: the likeliest first, what was typed among them. [correction]: what Space leaves in place of it. */
    class Guess(val words: List<String>, val correction: String?)
    private class Scored(val word: String, val score: Float, val whole: Boolean)
    private class Before(val next: Map<Int, Int>, val pairs: Map<String, Int>)

    private fun before(word: String?): Before? {
        if (word == null) return null
        val k = history.key(word); val id = lex.lookup(k)
        return Before(if (id < 0) emptyMap() else lex.next(id).withIndex().associate { (n, w) -> w to n }, history.after(k))
    }

    private fun likely(id: Int, word: String, b: Before?): Float {
        var s = PER_FREQ * if (id < 0) UNKNOWN else lex.freq(id).toFloat()
        val n = history.count(word); if (n > 0) s += LEARNT * ln(1f + n)
        if (b != null) { b.next[id]?.let { s += NEXT - .3f * it }; b.pairs[word]?.let { s += PAIR * ln(1f + it) } }
        return s
    }

    fun suggest(typed: String, prior: String?, show: Int = 5): Guess {
        val folded = Fold.fold(typed); if (folded.isEmpty()) return Guess(emptyList(), null)
        val letters = folded.toCharArray(); val taps = Taps(letters); val own = taps.spell(letters, letters.size); val b = before(prior)
        val scored = candidates(taps, folded, letters, own, b)
        val kept = cased(typed, keep(typed, folded, letters, own, scored, b))
        val out = arrayListOf(kept); if (kept != typed) out += typed
        val seen = out.mapTo(HashSet()) { it.lowercase() }
        for (s in scored) { if (out.size >= show) break; val w = cased(typed, s.word); if (seen.add(w.lowercase())) out += w }
        return Guess(out, kept.takeIf { it != typed })
    }

    private fun candidates(taps: Taps, folded: String, typed: CharArray, own: Float, b: Before?): List<Scored> {
        val n = typed.size; val firsts = LinkedHashSet<Char>().apply { add(typed[0]); addAll(Grid.near(typed[0], 1.6f).take(6)); if (n > 1) addAll(Grid.near(typed[1], 1f).take(3)) }
        val out = ArrayList<Scored>(); val w = CharArray(64)
        for (len in (n - 1).coerceAtLeast(1)..n + 1) for (first in firsts) lex.starting(first, len) { id ->
            val m = lex.letters(id, w)
            if (taps.plausible(w, m, FLOOR)) {
                val keys = taps.spell(w, m)
                if (keys >= FLOOR && (!lex.offensive(id) || lex.folded(id) == folded)) { val word = lex.word(id); out += Scored(word, keys + likely(id, word, b) - capital(word), true) }
            }
        }
        // Words that begin as typed: the commonest are weighed whole.
        val common = java.util.PriorityQueue<Int>(17) { x, y -> lex.freq(x) - lex.freq(y) }; val asNext = ArrayList<Int>()
        for (id in lex.prefix(folded)) if (lex.length(id) > n && !lex.offensive(id)) { common += id; if (common.size > 16) common.poll(); if (b != null && id in b.next) asNext += id }
        (common + asNext).distinct().map { likely(it, lex.word(it), b) to it }.sortedByDescending { it.first }.take(5).forEach { (l, id) -> out += Scored(lex.word(id), own + l - COMPLETING, false) }
        for ((word, its) in history.extra) {
            val whole = its.size <= n + 1; val keys = taps.spell(its, its.size, !whole)
            if (keys > FLOOR) out += Scored(word, keys + likely(-1, word, b) - if (whole) 0f else COMPLETING, whole)
        }
        out.sortByDescending { it.score }; return out
    }

    /** What Space leaves: a real word stays; anything else becomes the likeliest, if it clearly leads. */
    private fun keep(typed: String, folded: String, letters: CharArray, own: Float, scored: List<Scored>, b: Before?): String {
        val id = lex.lookup(typed).let { if (it >= 0 && lex.offensive(it) && lex.folded(it) != folded) -1 else it }
        if (id >= 0) { val w = lex.word(id); return if (w.length > 1 && w == w.uppercase() && typed != typed.uppercase()) typed else w }
        if (history.knows(typed)) return typed
        val best = scored.firstOrNull { it.whole } ?: return typed
        val next = scored.firstOrNull { it.whole && !it.word.equals(best.word, true) }
        val clear = next == null || best.score - next.score >= CLEAR
        return if (best.score > own + likely(-1, history.key(typed), b) && clear) best.word else typed
    }

    /** The likeliest to come next. */
    fun next(word: String, show: Int = 3): List<String> {
        val k = history.key(word); val out = history.after(k).filter { it.value >= 2 }.entries.sortedWith(compareBy({ -it.value }, { it.key })).mapTo(ArrayList()) { it.key }
        val id = lex.lookup(k); if (id >= 0) for (n in lex.next(id)) if (!lex.offensive(n)) lex.word(n).let { if (it !in out) out += it }
        return out.take(show)
    }

    private fun capital(w: String) = if (w[0].isUpperCase() && w != "I" && !w.startsWith("I'")) CAPITAL else 0f

    companion object {
        private const val PER_FREQ = .05f; private const val UNKNOWN = 45f; private const val LEARNT = .9f; private const val NEXT = 2.5f; private const val PAIR = 1.5f
        private const val COMPLETING = 1f; private const val CLEAR = 1f; private const val CAPITAL = 1.5f; private const val FLOOR = -12f
        /** In the capitals typed: Teh, The; TEH, THE. One the language capitalises keeps its own. */
        fun cased(typed: String, word: String) = when {
            typed.length > 1 && typed == typed.uppercase() && typed != typed.lowercase() -> word.uppercase()
            typed.firstOrNull()?.isUpperCase() == true && word.firstOrNull()?.isLowerCase() == true -> word.replaceFirstChar { it.uppercaseChar() }
            else -> word
        }
    }
}
