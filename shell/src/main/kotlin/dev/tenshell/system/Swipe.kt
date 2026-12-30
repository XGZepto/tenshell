package dev.tenshell.system

import kotlin.math.max
import kotlin.math.min

/**
 * BlackBerry 10's swipe up, by the navigator's own numbers on the Classic (720 x 720).
 * Where the app stands under the finger, and what letting go does. No Android in here.
 */
object Swipe {
    const val SCREEN = 720f
    const val EDGE = 40f            // a swipe starts in this band at the foot
    const val TAKE = 50f            // swipe_threshold: from here the app follows
    const val PEEK = 446f           // peek_width, peek_height
    const val TRAVEL = 240f         // peek_win_max
    const val HOLD = 0.8f           // peek_hold_threshold
    const val FLICK = 1.0f          // px/ms upwards
    const val CANCEL = -0.5f        // px/ms: moving down again
    const val STICK = 0.39f
    const val HUB_AT = 650f         // the finger past here opens the Hub
    const val FLIGHT_MS = 139f

    enum class End { HOME, BACK }

    /** 0 at full screen, 1 at the peek size. */
    fun lift(anchorY: Float, y: Float): Float {
        val t = ((anchorY - y) / TRAVEL).coerceIn(0f, 1f)
        return ease(t)
    }

    private fun ease(t: Float) = 2 * t - t * t

    fun size(lift: Float) = SCREEN + (PEEK - SCREEN) * lift

    /** How far the card and home stand to the right of the middle. */
    fun side(x: Float, y: Float): Float {
        val up = min(SCREEN - y, SCREEN / 3) / (SCREEN / 3)
        return max(0f, (x - SCREEN / 6) * ease(up.coerceIn(0f, 1f)) * STICK)
    }

    /** [up] is the finger's speed at the release, px/ms, positive upwards. */
    fun release(lift: Float, up: Float): End = when {
        lift < HOLD -> if (up > FLICK) End.HOME else End.BACK
        up < CANCEL -> End.BACK
        else -> End.HOME
    }

    fun inOut(t: Float) = if (t < .5f) 2 * t * t else 1 - (2 - 2 * t) * (2 - 2 * t) / 2
    fun outCubic(t: Float): Float { val r = 1 - t; return 1 - r * r * r }
}
