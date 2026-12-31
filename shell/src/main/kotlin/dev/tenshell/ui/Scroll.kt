package dev.tenshell.ui

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sign

/** Cascades style list scrolling that slows at 7000 px/s2 and springs at the ends. Units are px and seconds. */
class Scroll {
    var at = 0f; private set
    var end = 0f
    var moving = false; private set

    private var finger = 0f
    private var from = 0f; private var v = 0f; private var t0 = 0L
    private var spring = false; private var pull = 0f; private var pullV = 0f; private var home = 0f

    fun grab() { finger = at; moving = false; spring = false; gliding = false }

    fun drag(by: Float) {
        finger -= by
        at = when {
            finger < 0 -> -give(-finger)
            finger > end -> end + give(finger - end)
            else -> finger
        }
    }

    private fun give(x: Float) = PULL * (1 - exp(-x / (2 * PULL)))

    /** [speed] of the content, px/s, positive towards the end of the list. */
    fun release(speed: Float, now: Long) {
        t0 = now
        if (at < 0 || at > end) bounce(at, 0f, now)
        else { from = at; v = speed; moving = abs(speed) > 40; spring = false }
    }

    /** Scrolls to [place] in a third of a second, slowing down. */
    fun glide(place: Float, now: Long = System.nanoTime()) { from = at; aim = place.coerceIn(0f, end); t0 = now; spring = false; gliding = true; moving = true }
    private var aim = 0f; private var gliding = false

    fun to(place: Float) { at = place.coerceIn(0f, end); moving = false; gliding = false }

    private fun bounce(place: Float, speed: Float, now: Long) {
        home = if (place <= 0) 0f else end
        pull = place - home; pullV = speed; t0 = now; spring = true; moving = true
    }

    /** Advances one frame. Returns false when stopped. */
    fun step(now: Long): Boolean {
        if (!moving) return false
        val t = (now - t0) / 1e9f
        if (gliding) { val u = (t / .33f).coerceIn(0f, 1f); val r = 1 - u; at = from + (aim - from) * (1 - r * r * r); if (u >= 1f) { gliding = false; moving = false }; return moving }
        if (spring) {
            val e = exp(-W * t)
            at = home + (pull + (pullV + W * pull) * t) * e
            if (t > .1f && abs(at - home) < .5f) { at = home; moving = false }
            return moving
        }
        val stop = min(abs(v) / A, 2f)
        val u = min(t, stop)
        at = from + v * u - sign(v) * A * u * u / 2
        if (at < 0 || at > end) { val edge = if (at < 0) 0f else end; at = edge; bounce(edge, v - sign(v) * A * u, now) }
        else if (t >= stop) moving = false
        return moving
    }

    private companion object { const val A = 7000f; const val W = 18.85f; const val PULL = 216f }
}
