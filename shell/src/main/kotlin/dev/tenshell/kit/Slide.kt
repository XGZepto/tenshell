package dev.tenshell.kit

import android.view.Choreographer
import kotlin.math.PI
import kotlin.math.cos

/**
 * The keyboard's own move: 250 ms, eased both ways as a sine. It is told when it began, not only how far to go, so
 * that the word bar in its window and the page over it in another are at the same place in every frame.
 */
class Slide(private val moved: () -> Unit) : Choreographer.FrameCallback {
    var at = 0f; private set
    var to = 0f; private set
    var moving = false; private set
    private var from = 0f; private var since = 0L

    fun set(x: Float) { stop(); to = x; from = x; if (at != x) { at = x; moved() } }
    private fun stop() { moving = false; Choreographer.getInstance().removeFrameCallback(this) }

    /** To [x], from where it will be at [start] (uptime, ms). */
    fun go(x: Float, start: Long) {
        if (x == to) return
        from = place(start); to = x; since = start
        if (!moving) { moving = true; Choreographer.getInstance().postFrameCallback(this) }
    }
    private fun place(now: Long): Float { val t = ((now - since) / MS).coerceIn(0f, 1f); return if (!moving) at else from + (to - from) * (1 - cos(PI.toFloat() * t)) / 2 }

    override fun doFrame(nanos: Long) {
        val now = nanos / 1_000_000; val x = if (now >= since + MS) to else if (now < since) at else place(now)
        if (now >= since + MS) moving = false else Choreographer.getInstance().postFrameCallback(this)
        if (x != at || !moving) { at = x; moved() }
    }

    companion object {
        const val MS = 250f
        /** From the keyboard to the field: how tall it will be, and when it begins to. And back, when a page lets go of it. */
        const val BOARD = "dev.tenshell.board"
        /** Enough for the word to reach the other window before the frame it is for. */
        const val AHEAD = 14L
    }
}
