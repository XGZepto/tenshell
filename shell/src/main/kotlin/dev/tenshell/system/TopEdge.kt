package dev.tenshell.system

import android.graphics.Rect
import android.hardware.input.InputManagerGlobal
import android.os.Looper
import android.view.BatchedInputEventReceiver
import android.view.Choreographer
import android.view.Display
import android.view.InputEvent
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.VelocityTracker

/** Something pulled down from the status bar, either Quick Settings or the bedside clock. */
interface Drawn { fun pull(y: Float); fun letGo(speed: Float) }

/** Watches for a swipe down from the status bar. */
class TopEdge(private val inside: () -> Drawn? = { null }, private val what: () -> Drawn?) {
    private var drawn: Drawn? = null
    private val monitor = InputManagerGlobal.getInstance().monitorGestureInput("tenshell-top", Display.DEFAULT_DISPLAY)
    private val receiver = object : BatchedInputEventReceiver(monitor.inputChannel, Looper.getMainLooper(), Choreographer.getInstance()) {
        override fun onInputEvent(event: InputEvent) { try { if (event is MotionEvent) touch(event) } finally { finishInputEvent(event, true) } }
    }
    private val speed = VelocityTracker.obtain()
    private var watching = false; private var taken = false; private var y0 = 0f

    init { SurfaceControl.Transaction().use { it.setCrop(monitor.surface, Rect(0, 0, 720, Bar.HEIGHT)).apply() } }

    fun close() { receiver.dispose(); monitor.dispose(); speed.recycle() }

    private fun touch(e: MotionEvent) {
        val y = e.rawY
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { drawn = if (y < Bar.HEIGHT) what() else null; watching = drawn != null; taken = false; y0 = y; speed.clear() }
        if (!watching) return
        val moved = MotionEvent.obtain(e).apply { offsetLocation(e.rawX - e.x, e.rawY - e.y) }; speed.addMovement(moved); moved.recycle()
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (!taken && y - y0 > 16f) {
                    taken = true; monitor.pilferPointers()
                    // Scrolled content gets the swipe first, unless it came in from beyond the screen edge.
                    speed.computeCurrentVelocity(1)
                    if (y0 > EDGE && y0 > speed.yVelocity * LOOK) inside()?.let { drawn = it }
                }
                if (taken) drawn?.pull(y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                watching = false
                if (taken) { speed.computeCurrentVelocity(1); drawn?.letGo(if (e.actionMasked == MotionEvent.ACTION_CANCEL) -1f else speed.yVelocity) }
            }
        }
    }

    private companion object { const val EDGE = 10f; /** The time between touch samples, in ms. */ const val LOOK = 16f }
}
