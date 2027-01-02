package dev.tenshell.calc

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.acosh
import kotlin.math.asinh
import kotlin.math.atanh
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.tan
import kotlin.math.truncate

/**
 * The calculator without its screen. A sum is a list of pressed keys. A function opens its own bracket,
 * and [FOLLOWS] says which kind of key may follow which. A multiplication sign left out is added when the sum is worked out.
 */
class Sum(private val point: Char = '.') {
    class Past(val sum: String, val value: Double)

    var keys = listOf<String>(); private set
    /** The result, while one is shown. */
    var result: Double? = null; private set
    var error = false; private set
    private var worked = ""
    var answer = 0.0
    var memory: Double? = null
    var radians = false
    var past = listOf<Past>()

    /** Called when a key cannot go where it was pressed. */
    var refused: () -> Unit = {}
    /** Called before a new sum replaces a result. */
    var startingOver: () -> Unit = {}

    val done get() = result != null || error
    val clear get() = keys.isEmpty() && !done
    val line get() = if (done) worked else if (keys.isEmpty()) "0" else text(keys)
    val shown get() = result?.let(::write) ?: if (error) ERROR else line

    // ---- Undo

    private class Was(val keys: List<String>, val result: Double?, val error: Boolean, val worked: String, val answer: Double, val memory: Double?, val past: List<Past>)
    private val undo = ArrayDeque<Was>()
    val undoable get() = undo.isNotEmpty()
    private fun keep() { undo.addLast(Was(keys, result, error, worked, answer, memory, past)); if (undo.size > 50) undo.removeFirst() }
    private fun refuse() { undo.removeLastOrNull(); refused() }
    fun undo() { val w = undo.removeLastOrNull() ?: return; keys = w.keys; result = w.result; error = w.error; worked = w.worked; answer = w.answer; memory = w.memory; past = w.past }

    // ---- Keys

    fun press(k: String) {
        if (k !in KEYS) return
        keep()
        when (k) {
            "C" -> wipe()
            "=" -> work()
            "⌫" -> if (done) wipe() else keys = keys.dropLast(1)
            "+/−" -> sign()
            "M+" -> remember(1); "M−" -> remember(-1); "MC" -> memory = null
            "deg/rad" -> radians = !radians
            "MR" -> if (memory == null) refuse() else add(k)
            else -> add(k)
        }
    }

    private fun wipe() { keys = emptyList(); result = null; error = false; worked = "" }
    private fun restart() { if (done) startingOver(); wipe() }
    /** Clears the earlier sums too. */
    fun clearAll() { keep(); wipe(); past = emptyList() }
    fun forget(p: Past) { keep(); past = past - p }

    private fun add(k: String) {
        val kind = kind(k)
        // An operator after a result continues from it. Any other key starts a new sum.
        val from = if (!done) keys else if (kind == 1 || kind == 8 || k in RAISERS) listOf("ans") else emptyList()
        val next = after(from, k) ?: return refuse()
        restart(); keys = next
    }

    private fun after(list: List<String>, k: String): List<String>? {
        val kind = kind(k); val raiser = k in RAISERS; val end = ending(list)
        if (list.size >= 255 || ('0' + kind) !in FOLLOWS[end]) return null
        if (k == ")" && open(list) <= 0 || k == "." && pointed(list) || raiser && (end == 4 || end == 5)) return null
        val next = list.toMutableList()
        if (end == 1 && (kind == 1 || raiser)) next.removeAt(next.size - 1)
        if (next.isEmpty() && (kind == 1 || raiser)) next += if (k == "×10ʸ") "1" else "0"
        if (end == 2 && kind != 0) next.removeAt(next.size - 1)
        if (k == "." && end != 0) next += "0"
        if (kind == 0 && end == 0 && next.last() == "0" && (next.size == 1 || next[next.size - 2].let { kind(it) != 0 && it != "." })) next.removeAt(next.size - 1)
        next += k
        return next
    }

    /** Changes the sign of the last number, or of the next one. */
    private fun sign() {
        val from = if (done) emptyList() else keys; val end = ending(from)
        val next = when (end) {
            0, 2, 7 -> { val at = lastValue(from); if (from[at] == "neg") from.toMutableList().apply { removeAt(at) } else from.toMutableList().apply { add(at, "neg") } }
            4 -> from.dropLast(1)
            else -> after(from, "neg") ?: return refuse()
        }
        restart(); keys = next
    }

    /** Puts in a number from elsewhere, in place of the one being typed. */
    fun recall(value: Double) {
        keep()
        val list = if (done) emptyList() else keys
        val start = when (ending(list)) { 0, 2, 7 -> list.take(lastValue(list)); 6, 8 -> list + "×"; 4 -> list.dropLast(1); else -> list }
        restart(); keys = start + written(value)
    }
    fun paste(words: String): Boolean { recall(number(words) ?: return false); return true }

    private fun whole(): List<String>? { val l = if (ending(keys) == 2) keys.dropLast(1) else keys; return l.takeIf { it.isNotEmpty() && '3' in FOLLOWS[ending(it)] && open(it) == 0 } }

    private fun work() {
        val list = if (done) null else whole()
        if (list == null) { refuse(); return }
        val r = evaluate(list); worked = text(list); keys = emptyList()
        if (!r.isFinite()) { error = true; return }
        result = r; answer = r; past = (past + Past(worked, r)).takeLast(8)
    }

    private fun remember(by: Int) {
        val r = result ?: if (error) null else whole()?.let(::evaluate)
        if (r == null || !r.isFinite()) return refuse()
        memory = (memory ?: 0.0) + by * r
    }

    // ---- Reading the list of keys

    private fun kind(k: String) = when {
        k.length == 1 && k[0] in '0'..'9' -> 0
        k in OPERATORS || k == "x²" || k == "x⁻¹" -> 1
        k == "(" || k in FUNCTIONS || k in RAISERS -> 5
        k == "." -> 2; k == "=" -> 3; k == "neg" -> 4; k == ")" -> 6; k == "%" || k == "!" -> 8
        else -> 7
    }
    private fun ending(l: List<String>) = if (l.isEmpty()) 9 else l.last().let { if (it == "x²" || it == "x⁻¹") 6 else kind(it) }
    private fun open(l: List<String>) = l.sumOf { (if (kind(it) == 5) 1 else if (it == ")") -1 else 0).toInt() }
    private fun pointed(l: List<String>) = l.lastOrNull { kind(it) != 0 } == "."
    private fun lastValue(l: List<String>): Int {
        var i = l.size
        if (ending(l) == 7) i-- else while (i > 0 && (kind(l[i - 1]) == 0 || l[i - 1] == ".")) i--
        return if (i > 0 && i < l.size && l[i - 1] == "neg") i - 1 else i
    }
    private fun text(l: List<String>) = l.joinToString("") { if (it == ".") "$point" else WRITTEN[it] ?: if (it in FUNCTIONS) "$it(" else it }

    /** Ten digits. Numbers with more than ten places use the E form. */
    fun write(n: Double): String {
        if (n == 0.0) return "0"
        val d = BigDecimal(n).round(MathContext(10, RoundingMode.HALF_UP)).stripTrailingZeros(); val place = d.precision() - d.scale() - 1
        val s = if (place >= 10 || place < -11) d.movePointLeft(place).stripTrailingZeros().toPlainString() + "E$place" else d.toPlainString()
        return s.replace('.', point)
    }

    private fun written(v: Double): List<String> {
        val d = BigDecimal(abs(v).toString()).stripTrailingZeros(); val place = d.precision() - d.scale() - 1
        val digits = if (v != 0.0 && (place >= 16 || place < -11)) d.movePointLeft(place).stripTrailingZeros().toPlainString().map { "$it" } + "×10ʸ" + (if (place < 0) listOf("neg") else emptyList()) + "${abs(place)}".map { "$it" } + ")"
            else d.toPlainString().map { "$it" }
        return if (v < 0) listOf("neg") + digits else digits
    }

    // ---- Working it out

    private class Piece(val num: Double? = null, val op: String? = null, val opens: String? = null, val closes: Boolean = false, val post: String? = null, val times: Double? = null, val sign: Int = 1)

    private fun pieces(l: List<String>): MutableList<Piece> {
        val out = ArrayList<Piece>(); var sign = 1; var i = 0
        fun value(v: Double) { out += Piece(num = sign * v); sign = 1 }
        while (i < l.size) {
            val k = l[i]; val kind = kind(k); val last = out.lastOrNull()
            if ((kind == 7 || kind == 5 && k !in RAISERS) && last != null && (last.num != null || last.closes || last.post != null)) out += Piece(op = "×")
            when {
                kind == 0 -> { val t = StringBuilder(k); while (i + 1 < l.size && (kind(l[i + 1]) == 0 || l[i + 1] == ".")) t.append(l[++i]); value(t.toString().toDouble()) }
                k == "neg" -> sign = -1
                kind == 7 -> value(when (k) { "π" -> Math.PI; "e" -> Math.E; "ans" -> answer; else -> memory ?: 0.0 })
                k == ")" -> out += Piece(closes = true)
                kind == 8 || k == "x²" || k == "x⁻¹" -> out += Piece(post = k)
                kind == 1 -> out += Piece(op = k)
                else -> { if (k in RAISERS) out += Piece(op = k); out += Piece(opens = if (k in FUNCTIONS) k else "(", sign = sign); sign = 1 }
            }
            i++
        }
        return out
    }

    private fun evaluate(l: List<String>): Double {
        val all = pieces(l); val values = ArrayList<Double>(); val waiting = ArrayList<Piece>()
        fun pop() = values.removeAt(values.size - 1)
        fun reduce() { val o = waiting.removeAt(waiting.size - 1).op!!; val b = pop(); values += apply(pop(), o, b) }
        fun settle() { while (waiting.lastOrNull()?.op != null) reduce() }
        // "50+10%" at the end means ten percent of everything before it.
        val n = all.size
        if (n > 3 && all[n - 1].post == "%" && all[n - 2].num != null && (all[n - 3].op == "+" || all[n - 3].op == "−")) {
            val part = all[n - 2].num!! / 100; val times = if (all[n - 3].op == "+") 1 + part else 1 - part
            repeat(3) { all.removeAt(all.size - 1) }; all += Piece(times = times)
        }
        for (t in all) when {
            t.num != null -> values += t.num
            t.times != null -> { settle(); values += pop() * t.times }
            t.opens != null -> waiting += t
            t.closes -> { settle(); val f = waiting.removeAt(waiting.size - 1); val x = pop(); values += f.sign * (if (f.opens == "(") x else function(f.opens!!, x)) }
            t.post != null -> { val x = pop(); values += when (t.post) { "%" -> x / 100; "!" -> factorial(x); "x²" -> x * x; else -> 1 / x } }
            else -> {
                val mine = ORDER[t.op]!!
                while (true) { val theirs = ORDER[waiting.lastOrNull()?.op ?: break]!!; if (theirs < mine || theirs == mine && mine >= 3) break; reduce() }
                waiting += t
            }
        }
        settle()
        return values[0]
    }

    private fun apply(a: Double, o: String, b: Double): Double = when (o) {
        "+" -> a + b; "−" -> a - b; "×" -> a * b
        "÷" -> if (b == 0.0) Double.NaN else a / b
        "nPr" -> permutations(a, b)
        "nCr" -> (permutations(a, b) / factorial(b)).let { if (it.isNaN()) it else round(it) }
        "xʸ" -> if (a == 0.0 && b <= 0) Double.NaN else a.pow(b)
        "×10ʸ" -> a * 10.0.pow(b)
        // An odd root of a negative number is real.
        else -> if (b < 0 && abs(a % 2) == 1.0) -(-b).pow(1 / a) else b.pow(1 / a)
    }
    private fun permutations(n: Double, r: Double): Double {
        if (n < 0 || r < 0 || r > n || floor(n) != n || floor(r) != r || r > 10000) return Double.NaN
        var p = 1.0; var i = n - r + 1; while (i <= n && p.isFinite()) { p *= i; i++ }; return p
    }
    private fun factorial(n: Double): Double { if (n < 0 || floor(n) != n || n > 170) return Double.NaN; var f = 1.0; for (i in 2..n.toInt()) f *= i; return f }
    private fun turn(x: Double, f: (Double) -> Double): Double { val r = f(if (radians) x else Math.toRadians(x)); return if (abs(r) < 1e-15) 0.0 else r }
    private fun back(r: Double) = if (radians) r else Math.toDegrees(r)

    private fun function(f: String, x: Double): Double = when (f) {
        "√" -> kotlin.math.sqrt(x)
        "sin" -> turn(x, Math::sin); "cos" -> turn(x, Math::cos)
        "tan" -> if (abs(cos(if (radians) x else Math.toRadians(x))) < 1e-15) Double.NaN else turn(x, ::tan)
        "sin⁻¹" -> back(Math.asin(x)); "cos⁻¹" -> back(Math.acos(x)); "tan⁻¹" -> back(Math.atan(x))
        "sinh" -> Math.sinh(x); "cosh" -> Math.cosh(x); "tanh" -> Math.tanh(x)
        "sinh⁻¹" -> asinh(x); "cosh⁻¹" -> acosh(x); "tanh⁻¹" -> atanh(x)
        "log" -> Math.log10(x); "ln" -> Math.log(x); "eˣ" -> Math.exp(x); "10ˣ" -> 10.0.pow(x)
        "int" -> truncate(x)
        else -> BigDecimal(x.toString()).let { it.subtract(it.setScale(0, RoundingMode.DOWN)).toDouble() }
    }

    companion object {
        const val ERROR = "Math Error!"
        private val FUNCTIONS = setOf("sin", "cos", "tan", "log", "ln", "sin⁻¹", "cos⁻¹", "tan⁻¹", "sinh", "cosh", "tanh", "sinh⁻¹", "cosh⁻¹", "tanh⁻¹", "eˣ", "10ˣ", "int", "dec", "√")
        private val OPERATORS = setOf("+", "−", "×", "÷", "nPr", "nCr")
        /** Written after a number, with a bracket to fill. */
        private val RAISERS = setOf("xʸ", "ʸ√", "×10ʸ")
        private val KEYS = setOf("C", "⌫", "%", "+/−", ".", "=", "π", "e", "x²", "x⁻¹", "!", "ans", "(", ")", "M+", "M−", "MR", "MC", "deg/rad") + ('0'..'9').map { "$it" } + FUNCTIONS + OPERATORS + RAISERS
        private val WRITTEN = mapOf("sin⁻¹" to "arcsin(", "cos⁻¹" to "arccos(", "tan⁻¹" to "arctan(", "sinh⁻¹" to "arcsinh(", "cosh⁻¹" to "arccosh(", "tanh⁻¹" to "arctanh(",
            "eˣ" to "e^(", "10ˣ" to "10^(", "int" to "Int(", "dec" to "Dec(", "xʸ" to "^(", "ʸ√" to "x√(", "×10ʸ" to "×10^(", "x²" to "^(2)", "x⁻¹" to "^(-1)", "ans" to "Ans", "MR" to "M", "neg" to "-")
        /** Kinds: 0 digit, 1 operator, 2 point, 3 equals, 4 sign, 5 opening, 6 closing, 7 named value, 8 % or !, 9 nothing yet. */
        private val FOLLOWS = listOf("01235678", "012457", "0135678", "01245678", "0257", "02457", "135678", "135678", "13567", "01234567")
        /** Roots and anything tighter group from the right. */
        private val ORDER = mapOf("+" to 1.0, "−" to 1.0, "×" to 2.0, "÷" to 2.0, "×10ʸ" to 2.5, "ʸ√" to 3.0, "xʸ" to 4.0, "nCr" to 5.0, "nPr" to 6.0)

        /** Reads a pasted number. A single separator before exactly three digits groups thousands. */
        fun number(words: String): Double? {
            val m = Regex("^([-−]?)([\\d.,]+)$").find(words.trim().replace(Regex("[\\s\\u00a0\\u202f']"), "")) ?: return null
            val body = m.groupValues[2]; val last = maxOf(body.lastIndexOf('.'), body.lastIndexOf(','))
            val sep = body.getOrNull(last); val other = if (sep == '.') ',' else '.'
            val decimal = last >= 0 && (other in body || body.indexOf(sep!!) == last && body.length - last - 1 != 3)
            val whole = if (decimal) body.take(last) else body; val rest = if (decimal) body.drop(last + 1) else ""
            val group = if (decimal) other else sep
            if (group != null && group in whole && !Regex("^\\d{1,3}(\\$group\\d{3})+$").matches(whole)) return null
            val digits = if (group == null) whole else whole.replace("$group", "")
            if (!digits.all { it in '0'..'9' } || !rest.all { it in '0'..'9' } || (digits + rest).isEmpty()) return null
            return (digits.ifEmpty { "0" } + "." + rest.ifEmpty { "0" }).toDouble() * if (m.groupValues[1].isEmpty()) 1 else -1
        }
    }
}
