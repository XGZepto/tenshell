package dev.tenshell.typing

import kotlin.math.hypot

/**
 * Positions of the letters on a BlackBerry keyboard in key widths, with straight rows and the last one
 * key in.
 */
object Grid {
    private val x = FloatArray(26); private val y = FloatArray(26)
    init { for ((row, r) in listOf("qwertyuiop" to 0, "asdfghjkl" to 0, "zxcvbnm" to 1).withIndex()) for ((i, c) in r.first.withIndex()) { x[c - 'a'] = i + r.second.toFloat(); y[c - 'a'] = row * 1.1f } }
    /** The score of pressing [typed] for [meant]: 0 for the same key, lower for keys further apart. */
    fun score(typed: Char, meant: Char): Float {
        if (typed == meant) return 0f
        if (typed !in 'a'..'z' || meant !in 'a'..'z') return FAR
        val d = hypot(x[typed - 'a'] - x[meant - 'a'], y[typed - 'a'] - y[meant - 'a'])
        return (-d * d / (2 * SIGMA * SIGMA)).coerceAtLeast(FAR)
    }
    /** The letters within [far] key widths, nearest first. */
    fun near(c: Char, far: Float): List<Char> = if (c !in 'a'..'z') listOf(c) else ('a'..'z').filter { hypot(x[c - 'a'] - x[it - 'a'], y[c - 'a'] - y[it - 'a']) <= far }.sortedBy { hypot(x[c - 'a'] - x[it - 'a'], y[c - 'a'] - y[it - 'a']) }
    private const val SIGMA = .45f; const val FAR = -9f
}

/** Scores how well the pressed keys spell a word, with a penalty for extra, missing or swapped letters. */
class Taps(private val typed: CharArray) {
    private val n = typed.size
    private val scores = Array(n) { i -> FloatArray(26) { Grid.score(typed[i], 'a' + it) } }
    private fun score(i: Int, c: Char) = if (c in 'a'..'z') scores[i][c - 'a'] else Grid.score(typed[i], c)

    /** A quick check of whether the score could reach [floor], before the full calculation. */
    fun plausible(w: CharArray, m: Int, floor: Float): Boolean {
        var bound = 0f; var doubles = 0
        for (j in 0 until m) {
            val c = w[j]
            if (j > 0 && w[j - 1] == c) { doubles++; continue }
            if (c !in 'a'..'z') continue
            var best = MISSED
            for (i in (j - 1 - doubles).coerceIn(0, n) until minOf(j + 2, n)) best = maxOf(best, scores[i][c - 'a'])
            bound += best
            if (bound < floor) return false
        }
        return true
    }

    private var room = FloatArray(0)
    /** Scores the whole word, or with [prefix] only its beginning. */
    fun spell(w: CharArray, m: Int, prefix: Boolean = false): Float {
        val wide = m + 1; if (room.size < (n + 1) * wide) room = FloatArray((n + 1) * wide)
        val dp = room; java.util.Arrays.fill(dp, 0, (n + 1) * wide, NONE); dp[0] = 0f
        for (i in 0..n) for (j in 0..m) {
            var best = dp[i * wide + j]
            if (i > 0) best = maxOf(best, dp[(i - 1) * wide + j] + EXTRA)
            if (j > 0) best = maxOf(best, dp[i * wide + j - 1] + if (j > 1 && w[j - 1] == w[j - 2]) DOUBLE else MISSED)
            if (i > 0 && j > 0) best = maxOf(best, dp[(i - 1) * wide + j - 1] + score(i - 1, w[j - 1]))
            if (i > 1 && j > 1) best = maxOf(best, dp[(i - 2) * wide + j - 2] + score(i - 1, w[j - 2]) + score(i - 2, w[j - 1]) + SWAPPED)
            dp[i * wide + j] = best
        }
        if (!prefix) return dp[n * wide + m]
        var best = NONE; for (j in (n - 1).coerceAtLeast(0)..minOf(m, n + 1)) best = maxOf(best, dp[n * wide + j]); return best
    }

    private companion object { const val EXTRA = -4.5f; const val MISSED = -4.5f; const val DOUBLE = -1.5f; const val SWAPPED = -2.5f; const val NONE = -1e9f }
}
