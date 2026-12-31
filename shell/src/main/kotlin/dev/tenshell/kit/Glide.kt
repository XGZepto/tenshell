package dev.tenshell.kit

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import dev.tenshell.system.Swipe
import kotlin.math.abs
import kotlin.math.sqrt

/** An animated number that can be stopped or redirected at any time. */
class Glide(var at: Float = 0f, private val moved: () -> Unit) {
    private var run: ValueAnimator? = null
    val moving get() = run != null
    var to = at; private set

    fun set(x: Float) { stop(); to = x; if (at != x) { at = x; moved() } }
    fun stop() { run?.cancel(); run = null }

    fun go(x: Float, ms: Float, wait: Long = 0, ease: (Float) -> Float = Swipe::outCubic, end: () -> Unit = {}) {
        stop(); to = x
        val from = at
        if (from == x || ms <= 0f) { at = x; moved(); end(); return }
        run = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms.toLong(); startDelay = wait; interpolator = null
            addUpdateListener { at = from + (x - from) * ease(it.animatedFraction); moved() }
            addListener(object : AnimatorListenerAdapter() {
                private var cut = false
                override fun onAnimationCancel(a: Animator) { cut = true }
                override fun onAnimationEnd(a: Animator) { if (!cut) { run = null; end() } }
            })
            start()
        }
    }

    companion object {
        /** BlackBerry 10 animation time in ms for a distance in px on the Classic. */
        fun ms(px: Float) = (30f * sqrt(abs(px) / 9f)).coerceIn(150f, 700f)
        fun outQuart(t: Float): Float { val r = 1 - t; return 1 - r * r * r * r }
        fun straight(t: Float) = t
    }
}
