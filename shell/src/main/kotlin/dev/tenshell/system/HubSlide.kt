package dev.tenshell.system

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import kotlin.math.max
import kotlin.math.min

/** A lifted page taken to the right, off the Hub: how far it stands. */
class HubSlide(private val changed: () -> Unit) {
    var px = 0f; private set
    /** Far enough: let go, it goes on to the Hub. */
    var committed = false; private set
    /** Brought out and back again: let go, everything returns where it was. */
    var undone = false; private set
    private var near = 0f; private var far = 0f; private var mix = 0f
    private var run: ValueAnimator? = null

    fun move(dx: Float, x: Float) {
        near = max(0f, Swipe.STICK * (dx - 120f)); far = max(0f, min(Swipe.SCREEN, min(2.5f * (dx - 120f), x - 120f)))
        if (if (committed) dx < Swipe.HUB_OUT else dx >= Swipe.HUB_IN) {
            committed = !committed; if (!committed) undone = true
            go(mix, if (committed) 1f else 0f, Swipe.HUB_MS, { Swipe.inOut(it) }) { mix = it; place() }
        }
        place()
    }

    private fun place() { px = near + (far - near) * mix; changed() }

    fun toHub(end: () -> Unit) = go(px, Swipe.SCREEN, Swipe.HUB_LEFT_MS, { Swipe.outQuad(it) }, end) { px = it; changed() }
    fun back(ms: Float) = go(px, 0f, ms, { Swipe.inOut(it) }) { px = it; changed() }
    fun stop() { run?.cancel() }

    private fun go(from: Float, to: Float, ms: Float, ease: TimeInterpolator, end: () -> Unit = {}, step: (Float) -> Unit) {
        run?.cancel()
        run = ValueAnimator.ofFloat(from, to).apply {
            duration = ms.toLong(); interpolator = ease
            addUpdateListener { step(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                private var cut = false
                override fun onAnimationCancel(a: Animator) { cut = true }
                override fun onAnimationEnd(a: Animator) { if (!cut) end() }
            })
            start()
        }
    }
}

/** What a swipe up from the foot has hold of: the app in front, or home itself. */
interface Lift {
    var taken: Boolean
    val running: Boolean
    var anchorX: Float
    var anchorY: Float
    fun move(x: Float, y: Float)
    fun release(x: Float, y: Float, up: Float, canceled: Boolean)
}
