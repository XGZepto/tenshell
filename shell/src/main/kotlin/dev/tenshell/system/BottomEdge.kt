package dev.tenshell.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.hardware.input.InputManagerGlobal
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.BatchedInputEventReceiver
import android.view.Choreographer
import android.view.Display
import android.view.InputEvent
import android.view.MotionEvent
import android.view.SurfaceControl
import android.view.VelocityTracker
import dev.tenshell.home.HomeActivity
import dev.tenshell.home.HomeLift

fun homeIntent(context: Context): Intent = Intent(Intent.ACTION_MAIN)
    .addCategory(Intent.CATEGORY_HOME)
    .setComponent(ComponentName(context, HomeActivity::class.java))
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

/**
 * Watches the band at the foot of the screen. It only listens: a tap there still reaches the
 * app, until a swipe passes the threshold and takes the finger over.
 */
class BottomEdge(private val context: Context, private val recents: RecentTasks) {
    private val monitor = InputManagerGlobal.getInstance().monitorGestureInput("tenshell-edge", Display.DEFAULT_DISPLAY)
    private val receiver = object : BatchedInputEventReceiver(monitor.inputChannel, Looper.getMainLooper(), Choreographer.getInstance()) {
        override fun onInputEvent(event: InputEvent) {
            try { if (event is MotionEvent) touch(event) } finally { finishInputEvent(event, true) }
        }
    }
    private val main = Handler(Looper.getMainLooper())
    private val speed = VelocityTracker.obtain()
    private var downY = 0f
    private var watching = false
    private var lift: Lift? = null
    private var onHome = false

    init {
        // Its region is its surface's own: cut to the band, touches elsewhere never wake us.
        SurfaceControl.Transaction().use {
            it.setCrop(monitor.surface, Rect(0, (Swipe.SCREEN - Swipe.EDGE).toInt(), Swipe.SCREEN.toInt(), Swipe.SCREEN.toInt())).apply()
        }
    }

    fun close() { receiver.dispose(); monitor.dispose(); speed.recycle() }

    private fun touch(e: MotionEvent) {
        val x = e.rawX; val y = e.rawY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                onHome = HomeActivity.inFront
                watching = y >= Swipe.SCREEN - Swipe.EDGE && lift?.running != true && ShellService.cover?.up != true && ShellService.sheet?.open != true
                downY = y
                speed.clear(); track(e)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!watching) return
                track(e)
                // Ask for the app early, so it is in hand when it has to move.
                if (lift == null && downY - y > ASK) {
                    val home = HomeActivity.view
                    lift = if (onHome) home?.let { HomeLift(it) { lift = null } } else AppLift(context, main, e.eventTime) { lift = null }.also { recents.take(context, homeIntent(context), e.eventTime, it.runner) }
                }
                lift?.let {
                    if (!it.taken && downY - y >= Swipe.TAKE) { monitor.pilferPointers(); it.taken = true; it.anchorX = x; it.anchorY = y }
                    if (it.taken) it.move(x, y)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!watching) return
                watching = false
                track(e)
                speed.computeCurrentVelocity(1)
                val up = -speed.yVelocity
                lift?.release(x, y, up, e.actionMasked == MotionEvent.ACTION_CANCEL)
            }
            MotionEvent.ACTION_POINTER_DOWN -> if (lift?.taken != true) watching = false
        }
    }

    private fun track(e: MotionEvent) {
        val moved = MotionEvent.obtain(e).apply { offsetLocation(e.rawX - e.x, e.rawY - e.y) }
        speed.addMovement(moved); moved.recycle()
    }

    private companion object { const val ASK = 16f }
}
