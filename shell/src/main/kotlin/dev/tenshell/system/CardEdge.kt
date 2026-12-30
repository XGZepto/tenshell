package dev.tenshell.system

import android.content.Context
import android.graphics.Rect
import android.hardware.input.InputManagerGlobal
import android.os.Handler
import android.os.Looper
import android.view.BatchedInputEventReceiver
import android.view.Choreographer
import android.view.Display
import android.view.InputEvent
import android.view.MotionEvent
import android.view.RemoteAnimationTarget
import android.view.SurfaceControl
import android.view.VelocityTracker
import dev.tenshell.home.HomeActivity
import dev.tenshell.kit.Glide

/** An app that came over the Hub as a card goes back as one: under the finger, from its left edge. */
class CardEdge(private val context: Context, private val recents: RecentTasks) {
    private val monitor = InputManagerGlobal.getInstance().monitorGestureInput("tenshell-card", Display.DEFAULT_DISPLAY)
    private val receiver = object : BatchedInputEventReceiver(monitor.inputChannel, Looper.getMainLooper(), Choreographer.getInstance()) {
        override fun onInputEvent(event: InputEvent) { try { if (event is MotionEvent) touch(event) } finally { finishInputEvent(event, true) } }
    }
    private val main = Handler(Looper.getMainLooper())
    private val speed = VelocityTracker.obtain()
    private var watching = false; private var taken = false; private var x0 = 0f; private var y0 = 0f
    private var card: Card? = null

    init { SurfaceControl.Transaction().use { it.setCrop(monitor.surface, Rect(0, Bar.HEIGHT, BAND, (Swipe.SCREEN - Swipe.EDGE).toInt())).apply() } }

    fun close() { receiver.dispose(); monitor.dispose(); speed.recycle() }

    private fun touch(e: MotionEvent) {
        val x = e.rawX; val y = e.rawY
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { watching = Moves.overHub && card == null && ShellService.cover?.up != true && ShellService.sheet?.open != true; taken = false; x0 = x; y0 = y; speed.clear() }
        if (!watching) return
        val moved = MotionEvent.obtain(e).apply { offsetLocation(e.rawX - e.x, e.rawY - e.y) }; speed.addMovement(moved); moved.recycle()
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val dx = x - x0; val dy = Math.abs(y - y0)
                if (!taken && dy > 14 && dy > dx) { watching = false; card?.let { it.go(false) }; return }
                if (card == null && dx > 8) card = Card().also { recents.take(context, homeIntent(context), e.eventTime, it.runner) }
                if (!taken && dx > 20) { taken = true; monitor.pilferPointers() }
                if (taken) card?.move((dx - SLOP).coerceIn(0f, Swipe.SCREEN))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                watching = false; speed.computeCurrentVelocity(1); val v = speed.xVelocity
                card?.let { it.go(taken && e.actionMasked == MotionEvent.ACTION_UP && (v >= .4f || (v > -.4f && it.at > .42f * Swipe.SCREEN))) }
            }
        }
    }

    private inner class Card {
        var at = 0f; private set
        private var controller: Controller? = null
        private var leash: SurfaceControl? = null
        private var then: (() -> Unit)? = null
        private val x = Glide { place() }
        val runner = object : Runner() {
            override fun started(controller: Controller, apps: Array<RemoteAnimationTarget>) { main.post {
                this@Card.controller = controller; leash = apps.firstOrNull { it.mode == RemoteAnimationTarget.MODE_CLOSING }?.leash
                SurfaceControl.Transaction().use { t -> apps.filter { it.mode == RemoteAnimationTarget.MODE_OPENING }.forEach { t.setAlpha(it.leash, 1f).show(it.leash) }; t.apply() }
                place(); then?.invoke()
            } }
            override fun canceled() { main.post { card = null } }
        }

        fun move(px: Float) { x.set(px) }
        private fun place() {
            at = x.at
            leash?.let { l -> SurfaceControl.Transaction().use { it.setPosition(l, at, 0f).apply() } }
            HomeActivity.hub?.dim(.34f * (1 - at / Swipe.SCREEN))
        }
        fun go(away: Boolean) {
            val act = { x.go(if (away) Swipe.SCREEN else 0f, Glide.ms(if (away) Swipe.SCREEN - at else at)) { end(away) } }
            if (controller != null) act() else then = act
        }
        private fun end(away: Boolean) {
            if (away) Moves.landed()
            val c = controller ?: return
            Choreographer.getInstance().postFrameCallback { AppLift.work.execute { c.finish(away); main.post { card = null } } }
        }
    }

    private companion object { const val BAND = 28; const val SLOP = 20f }
}
