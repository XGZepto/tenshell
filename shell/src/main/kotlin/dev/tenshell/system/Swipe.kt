package dev.tenshell.system

/**
 * BlackBerry 10's swipe up, with the navigator's numbers on the Classic (720 x 720).
 * It gives the app position under the finger and the result of letting go. No Android code.
 */
object Swipe {
    const val SCREEN = 720f
    const val EDGE = 40f            // A swipe starts in this area at the bottom.
    const val TAKE = 50f            // swipe_threshold, where the app starts to follow
    const val PEEK = 446f           // peek_width, peek_height
    const val TRAVEL = 240f         // peek_win_max
    const val HOLD = 0.8f           // peek_hold_threshold
    const val FLICK = 1.0f          // px/ms upward
    const val CANCEL = -0.5f        // px/ms, moving back down
    const val STICK = 0.39f
    const val HUB_IN = 252f         // The Hub appears this far to the right.
    const val HUB_OUT = 158f        // The Hub hides again below this.
    const val HUB_MS = 250f; const val HUB_LEFT_MS = 212f   // Duration while held, and after release.
    const val FLIGHT_MS = 139f

    enum class End { HOME, BACK }

    /** Returns 0 at full screen and 1 at peek size. */
    fun lift(anchorY: Float, y: Float): Float {
        val t = ((anchorY - y) / TRAVEL).coerceIn(0f, 1f)
        return ease(t)
    }

    private fun ease(t: Float) = 2 * t - t * t

    fun size(lift: Float) = SCREEN + (PEEK - SCREEN) * lift

    /** [up] is the finger's speed at release in px/ms, positive upward. */
    fun release(lift: Float, up: Float): End = when {
        lift < HOLD -> if (up > FLICK) End.HOME else End.BACK
        up < CANCEL -> End.BACK
        else -> End.HOME
    }

    fun inOut(t: Float) = if (t < .5f) 2 * t * t else 1 - (2 - 2 * t) * (2 - 2 * t) / 2
    fun outQuad(t: Float) = 1 - (1 - t) * (1 - t)
    fun outCubic(t: Float): Float { val r = 1 - t; return 1 - r * r * r }
}
