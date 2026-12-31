package dev.tenshell.people

/** Matches typed text against names and numbers. */
object Match {
    fun digits(s: String) = s.filter { it in '0'..'9' }

    /** Numbers match on their last nine digits, so the country code does not matter. */
    fun same(a: String, b: String): Boolean {
        val x = digits(a); val y = digits(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return if (x.length < 9 || y.length < 9) x == y else x.takeLast(9) == y.takeLast(9)
    }

    /** The dial pad key for a letter. */
    fun key(c: Char): Char = when (val l = plain(c)) {
        in 'a'..'c' -> '2'; in 'd'..'f' -> '3'; in 'g'..'i' -> '4'; in 'j'..'l' -> '5'; in 'm'..'o' -> '6'; in 'p'..'s' -> '7'; in 't'..'v' -> '8'; in 'w'..'z' -> '9'
        in '0'..'9' -> l; else -> ' '
    }
    fun plain(c: Char): Char = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).first().lowercaseChar()

    private fun words(name: String): List<Int> = name.indices.filter { it == 0 && name[0].isLetterOrDigit() || it > 0 && name[it].isLetterOrDigit() && !name[it - 1].isLetterOrDigit() }

    /** The range in the name where a word starts with these letters. */
    fun letters(name: String, typed: String): IntRange? {
        if (typed.isEmpty()) return null
        return words(name).firstOrNull { w -> w + typed.length <= name.length && typed.indices.all { plain(name[w + it]) == plain(typed[it]) } }?.let { it until it + typed.length }
    }
    /** The range in the name where a word matches these dial pad keys. */
    fun keys(name: String, typed: String): IntRange? {
        if (typed.isEmpty()) return null
        return words(name).firstOrNull { w -> w + typed.length <= name.length && typed.indices.all { key(name[w + it]) == typed[it] } }?.let { it until it + typed.length }
    }
    /** The range in a formatted number that matches these digits, ignoring spaces and dashes. */
    fun number(shown: String, typed: String): IntRange? {
        if (typed.isEmpty()) return null
        val at = shown.indices.filter { shown[it] in '0'..'9' }
        val n = at.map { shown[it] }.joinToString("").indexOf(typed)
        return if (n < 0) null else at[n]..at[n + typed.length - 1]
    }
}

/** Dial pad input: digits and keyboard letters. Letters count as digits until one has no digit. */
class Typed {
    /** The number typed so far. */
    var number = ""; private set
    /** The keys typed as letters since the number was last changed another way. */
    var keyed = ""; private set
    private var base = ""
    private val digitOf = HashMap<Int, Char?>()

    /** True if the letters can't be a number, so they are a name. */
    val name get() = keyed.indices.any { digitOf[it] == null }
    val letters get() = if (keyed.any(Char::isLetter)) keyed else ""
    val empty get() = number.isEmpty() && keyed.isEmpty()

    /** A keyboard key with its letter and its printed digit, if any. */
    fun key(c: Char, digit: Char?) {
        if (keyed.isEmpty()) base = number
        digitOf[keyed.length] = if (c.isDigit() || c in "+*#") c else digit
        keyed += c; follow()
    }
    private fun follow() { number = if (name) base else base + keyed.indices.mapNotNull { digitOf[it] }.joinToString("") }
    fun add(s: String) { keyed = ""; number += s }
    fun set(s: String) { keyed = ""; number = s }
    fun back() {
        if (keyed.isNotEmpty()) { keyed = keyed.dropLast(1); if (keyed.isEmpty()) number = base else follow() } else number = number.dropLast(1)
    }
    fun clear() { keyed = ""; number = "" }
}

/** A found number and the matched ranges. */
class Hit(val who: Person, val number: Number, val inName: IntRange?, val inNumber: IntRange?)

/** Letters search names. Digits search numbers and names on those dial pad keys. */
fun find(all: List<Person>, t: Typed, show: (String) -> String, most: Int = 21): List<Hit> {
    val d = if (t.name) "" else Match.digits(t.number); val l = t.letters
    val named = ArrayList<Hit>(); val rest = ArrayList<Hit>()
    for (p in all) for (n in p.numbers) {
        if (!n.speaks) continue
        val byLetter = Match.letters(p.name, l)
        val byKey = if (l.isEmpty()) Match.keys(p.name, d) else null
        val by = if (d.length >= if (l.isEmpty()) 1 else 3) Match.number(show(n.number), d) else null
        if (byLetter != null || byKey != null) named += Hit(p, n, byLetter ?: byKey, by) else if (by != null) rest += Hit(p, n, null, by)
        if (named.size >= most) return named
    }
    return (named + rest).take(most)
}
