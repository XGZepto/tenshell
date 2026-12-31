package dev.tenshell.home

import kotlin.math.roundToInt

/** Where the icons stand on their pages, and where a carried one would go. */
object Places {
    const val COLS = 5; const val PER_PAGE = 15; private const val PITCH = 135f; private const val ROW = 179f

    /** The middle of icon [n], from the left of the first page. */
    fun x(n: Int) = n / PER_PAGE * 720f + 90f + PITCH * (n % COLS)
    fun y(n: Int) = 121f + ROW * (n % PER_PAGE / COLS)

    /** The gap nearest to an icon's middle on a page of [count]: 0 before the first one, 5 and more in the rows below. */
    class Gap(val before: Int, val x: Float, val y: Float)
    fun gap(x: Float, y: Float, count: Int): Gap {
        val row = ((y - 31f) / ROW).toInt().coerceIn(0, PER_PAGE / COLS - 1); val col = ((x - 22.5f) / PITCH).roundToInt().coerceIn(0, COLS)
        val n = row * COLS + col
        if (n <= count) return Gap(n, 22.5f + PITCH * col, 66f + ROW * row)
        val r = maxOf(0, count - 1) / COLS
        return Gap(count, 22.5f + PITCH * (count - r * COLS), 66f + ROW * r)
    }

    /** The new place of the icon at [from], put down in the gap before [before] on [page]: it stays on that page. */
    fun to(from: Int, page: Int, before: Int, size: Int): Int {
        val first = page * PER_PAGE; val at = first + before
        return (if (from < at) maxOf(at - 1, first) else minOf(at, first + PER_PAGE - 1)).coerceIn(0, size - 1)
    }

    fun <T> moved(list: List<T>, from: Int, to: Int) = list.toMutableList().apply { add(to, removeAt(from)) }.toList()

    /** As they were left; what is new since then comes last, by name. Never touched, all go by name. */
    fun <T> sorted(list: List<T>, order: List<String>, key: (T) -> String, name: (T) -> String): List<T> {
        val at = order.withIndex().associate { (i, k) -> k to i }
        return list.sortedWith(compareBy({ at[key(it)] ?: Int.MAX_VALUE }, { name(it).lowercase() }))
    }

    /** How far the icons are drawn in, 0..1, so long after the start: in, a rest, out, a short rest. */
    fun pulse(ms: Long): Float {
        val t = ms % 1190
        fun ease(k: Float) = (1 - kotlin.math.cos(k * Math.PI.toFloat())) / 2
        return when { t < 500 -> ease(t / 500f); t < 650 -> 1f; t < 1150 -> 1 - ease((t - 650) / 500f); else -> 0f }
    }
}
