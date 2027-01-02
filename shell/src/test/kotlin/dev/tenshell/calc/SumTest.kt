package dev.tenshell.calc

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SumTest {
    private fun sum(keys: String, point: Char = '.') = Sum(point).also { s -> type(s, keys) }
    private fun type(s: Sum, keys: String) = keys.split(" ").forEach(s::press)

    @Test fun writesKeys() { for ((keys, line) in listOf(
        "0 5" to "5",
        "1 + 0 5" to "1+5",
        ". 0 5" to "0.05",
        "." to "0.",
        "1 . 5 ." to "1.5",
        "2 × ." to "2×0.",
        "5 . +" to "5+",
        "2 + ×" to "2×",
        "+" to "0+",
        "×10ʸ" to "1×10^(",
        "sin 3 0 )" to "sin(30)",
        "2 sin 3" to "2sin(3",
        "2 xʸ 3" to "2^(3",
        "3 ʸ√ 8" to "3x√(8",
        "4 x²" to "4^(2)",
        "4 x⁻¹" to "4^(-1)",
        "eˣ 2 ) + 10ˣ 3" to "e^(2)+10^(3",
        "sin⁻¹ int dec" to "arcsin(Int(Dec(",
        "2 )" to "2",
        "( )" to "(",
        "( 3 ) 2" to "(3)",
        "π 2" to "π",
        "%" to "0",
        "2 + %" to "2+",
        "ans" to "Ans",
        "1 2 +/−" to "-12",
        "1 2 +/− +/−" to "12",
        "5 + 3 +/−" to "5+-3",
        "5 × +/− 3" to "5×-3",
        "2 + π +/−" to "2+-π",
        "q" to "0",
    )) assertEquals(line, sum(keys).line, keys) }

    @Test fun worksOut() { for ((keys, out, line) in listOf(
        Triple("1 2 + 3", "15", "12+3"),
        Triple("9 − 4", "5", "9−4"),
        Triple("6 × 7", "42", "6×7"),
        Triple("7 ÷ 2", "3.5", "7÷2"),
        Triple("2 + 3 × 4", "14", "2+3×4"),
        Triple("8 ÷ 4 × 2", "4", "8÷4×2"),
        Triple("9 − 4 − 3", "2", "9−4−3"),
        Triple("5 .", "5", "5"),
        Triple(". 1 + . 2", "0.3", "0.1+0.2"),
        Triple("5 0 %", "0.5", "50%"),
        Triple("5 0 + 1 0 %", "55", "50+10%"),
        Triple("5 0 − 1 0 %", "45", "50−10%"),
        Triple("5 0 × 1 0 %", "5", "50×10%"),
        Triple("2 × 5 0 + 1 0 %", "110", "2×50+10%"),
        Triple("1 0 % + 5 0", "50.1", "10%+50"),
        Triple("( 2 + 3 ) × 4", "20", "(2+3)×4"),
        Triple("2 ( 3 + 4 )", "14", "2(3+4)"),
        Triple("2 π", "6.283185307", "2π"),
        Triple("√ 9 ) √ 4 )", "6", "√(9)√(4)"),
        Triple("2 × ( 1 + ( 2 × 3 ) )", "14", "2×(1+(2×3))"),
        Triple("5 +/− x²", "25", "-5^(2)"),
        Triple("+/− ( 3 + 2 )", "-5", "-(3+2)"),
        Triple("sin 3 0 )", "0.5", "sin(30)"),
        Triple("1 + √ 4 + 5 ) × 2", "7", "1+√(4+5)×2"),
        Triple("2 × 3 xʸ 2 )", "18", "2×3^(2)"),
        Triple("2 xʸ 3 ) xʸ 2 )", "512", "2^(3)^(2)"),
        Triple("3 ʸ√ 8 )", "2", "3x√(8)"),
        Triple("3 ʸ√ 8 +/− )", "-2", "3x√(-8)"),
        Triple("2 ×10ʸ 3 ) + 1", "2001", "2×10^(3)+1"),
        Triple("6 ÷ 2 ×10ʸ 3 )", "0.003", "6÷2×10^(3)"),
        Triple("5 !", "120", "5!"),
        Triple("5 nPr 2", "20", "5nPr2"),
        Triple("1 + 5 nCr 2", "11", "1+5nCr2"),
        Triple("4 x⁻¹", "0.25", "4^(-1)"),
        Triple("int 7 . 2 5 )", "7", "Int(7.25)"),
        Triple("dec 7 . 2 5 )", "0.25", "Dec(7.25)"),
        Triple("10ˣ 3 )", "1000", "10^(3)"),
        Triple("sin⁻¹ 1 )", "90", "arcsin(1)"),
        Triple("sin 1 8 0 )", "0", "sin(180)"),
        Triple("sinh⁻¹ sinh 2 ) )", "2", "arcsinh(sinh(2))"),
        Triple("log 1 0 0 ) + ln e )", "3", "log(100)+ln(e)"),
    )) { val s = sum("$keys ="); assertEquals(out, s.shown, keys); assertEquals(line, s.line, keys) } }

    @Test fun mathErrors() { for (keys in listOf("5 ÷ 0", "tan 9 0 )", "0 x⁻¹", "2 nPr 3", "2 . 5 !", "cosh⁻¹ 0 )", "√ 1 +/− )", "ln 0 )")) {
        val s = sum("$keys ="); assertEquals(Sum.ERROR, s.shown, keys); assertTrue(s.past.isEmpty()); s.press("3"); assertEquals("3", s.line)
    } }

    @Test fun refuses() {
        var n = 0; val s = Sum().apply { refused = { n++ } }
        type(s, "2 )"); assertEquals(1, n); type(s, "+ ="); assertEquals(2, n); type(s, "( 3 ="); assertEquals(3, n)
        assertNull(s.result); type(s, "⌫ ⌫ ⌫ ⌫"); assertTrue(s.clear)
    }

    @Test fun afterAResult() {
        val s = sum("2 + 3 = × 4"); assertEquals("Ans×4", s.line)
        type(s, "="); assertEquals("20", s.shown); type(s, "x²"); assertEquals("Ans^(2)", s.line)
        type(s, "= 7"); assertEquals("7", s.line); type(s, "= sin"); assertEquals("sin(", s.line)
    }

    @Test fun tenDigits() { for ((n, t) in listOf(1 / 3.0 to "0.3333333333", 2 / 3.0 * 100 to "66.66666667", 1234567890.0 to "1234567890", 12345678901.0 to "1.23456789E10", 1e21 to "1E21",
        -2.5e16 to "-2.5E16", .000000123 to "0.000000123", 1e-12 to "1E-12", 0.0 to "0", 100.0 to "100")) assertEquals(t, Sum().write(n)) }

    @Test fun decimalComma() { val s = sum("1 2 . 5", ','); assertEquals("12,5", s.line); type(s, "× 3 ="); assertEquals("37,5", s.shown) }

    @Test fun backspace() {
        val s = sum("1 2 + sin 3 ⌫"); assertEquals("12+sin(", s.line); type(s, "⌫"); assertEquals("12+", s.line)
        type(s, "⌫ ⌫ ⌫ ⌫"); assertEquals("0", s.line); type(s, "2 × 3 = ⌫"); assertTrue(s.clear)
    }

    @Test fun earlierSums() {
        val s = Sum(); for (i in 1..10) type(s, "${i % 10} + 1 =")
        assertEquals(8, s.past.size); assertEquals("0+1", s.past.last().sum); assertEquals(1.0, s.past.last().value)
        type(s, "C"); assertEquals(8, s.past.size); s.forget(s.past[0]); assertEquals(7, s.past.size); s.clearAll(); assertTrue(s.past.isEmpty())
    }

    @Test fun undoes() { val s = sum("4 + 1 ="); s.undo(); assertEquals("4+1", s.line); assertTrue(s.past.isEmpty()); repeat(3) { s.undo() }; assertEquals("0", s.line); assertFalse(s.undoable) }

    @Test fun recalls() {
        val s = sum("2 + 7"); s.recall(-1.5); assertEquals("2+-1.5", s.line); type(s, "×"); s.recall(4.0); assertEquals("2+-1.5×4", s.line)
        type(s, "="); s.recall(2e21); assertEquals("2×10^(21)", s.line); type(s, "="); assertEquals("2E21", s.shown)
    }

    @Test fun pastes() {
        for ((words, n) in listOf("42" to 42.0, "  12.5\n" to 12.5, "1,234,567" to 1234567.0, "1 234 567" to 1234567.0, "3,5" to 3.5, "1.234,5" to 1234.5, "1,234.5" to 1234.5, "-7" to -7.0)) assertEquals(n, Sum.number(words), words)
        for (words in listOf("hello", "", "1.2.3,4,5")) assertNull(Sum.number(words), words)
    }

    @Test fun radiansAndMemory() {
        val s = sum("deg/rad cos π ) ="); assertEquals("-1", s.shown)
        val m = sum("5 M+ C 1 + 2 M+"); assertEquals(8.0, m.memory); type(m, "C 2 M− C 4 × MR"); assertEquals("4×M", m.line); type(m, "="); assertEquals("24", m.shown)
        type(m, "MC"); assertNull(m.memory)
    }

    @Test fun convertsUnits() {
        fun units(kind: String) = Units.all.first { it.name == kind }.units
        fun turn(kind: String, a: String, b: String, x: Double) = Units.convert(x, units(kind).first { it.sign == a }, units(kind).first { it.sign == b })
        assertEquals(212.0, turn("Temperature", "°C", "°F", 100.0), 1e-9); assertEquals(1609.344, turn("Length", "mi", "m", 1.0), 1e-9); assertEquals(0.45359237, turn("Weight", "lb", "kg", 1.0), 1e-12)
    }
}
