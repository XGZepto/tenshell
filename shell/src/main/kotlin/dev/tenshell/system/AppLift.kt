package dev.tenshell.system

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.RemoteAnimationTarget
import android.view.SurfaceControl
import android.window.TaskSnapshotManager
import dev.tenshell.home.FrameLook
import dev.tenshell.home.HomeActivity
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** One swipe: the app in front as a card under the finger, until it is an Active Frame, back, or gone for the Hub. */
class AppLift(private val context: Context, private val main: Handler, private val began: Long, private val done: () -> Unit) {
    var taken = false
        set(on) { field = on; ShellService.bar?.invalidate() }
    var anchorX = 0f; var anchorY = 0f
    var running = true
        private set

    private var controller: Controller? = null
    private var app: RemoteAnimationTarget? = null
    private var lift = 0f
    private var side = 0f
    /** The Hub coming in while the finger is still down: 0 not at all, 1 there. */
    private var hub = 0f
    private var hubMove: ValueAnimator? = null
    private var toHub = false
    private var ending: (() -> Unit)? = null
    private var ended = false
    init { current = this }
    private val pace = Pace()

    val runner = object : Runner() {
        override fun started(controller: Controller, apps: Array<RemoteAnimationTarget>) { main.post { start(controller, apps) } }
        override fun canceled() { main.post { Log.i(TAG, "lift canceled"); stop() } }
    }

    private fun start(c: Controller, apps: Array<RemoteAnimationTarget>) {
        controller = c
        app = apps.firstOrNull { it.mode == RemoteAnimationTarget.MODE_CLOSING }
        Log.i(TAG, "app in hand ${SystemClock.uptimeMillis() - began} ms after asking, ${apps.size} targets")
        if (app == null) { finish(false); return }
        // Home is handed over hidden, for its launcher to bring in: under a lifted app it simply stands there.
        SurfaceControl.Transaction().use { t ->
            apps.filter { it.mode == RemoteAnimationTarget.MODE_OPENING }.forEach { t.setAlpha(it.leash, 1f).show(it.leash) }
            t.apply()
        }
        if (taken) place()
        ending?.invoke()
    }

    fun move(x: Float, y: Float) {
        if (ended) return
        pace.start()
        lift = Swipe.lift(anchorY, y)
        val dx = x - anchorX
        side = Swipe.side(dx, y)
        if (!toHub && dx >= Swipe.HUB_IN && lift > .1f) bring(true) else if (toHub && dx < Swipe.HUB_OUT) bring(false)
        place()
    }

    fun release(x: Float, y: Float, up: Float, canceled: Boolean) {
        if (ended) return
        ended = true
        val end = if (!taken || canceled) Swipe.End.BACK else Swipe.release(lift, up)
        Log.i(TAG, "let go: lift=%.2f up=%.2f px/ms -> %s".format(lift, up, end))
        whenInHand { if (toHub && !canceled) showHub() else if (end == Swipe.End.HOME) toFrame() else back() }
    }

    private fun whenInHand(then: () -> Unit) { if (controller != null) then() else ending = then }

    private fun place() {
        val size = Swipe.size(lift)
        val at = side + (Swipe.SCREEN - side) * hub
        draw((Swipe.SCREEN - size) / 2 + at, (Swipe.SCREEN - size) / 2, size / Swipe.SCREEN, Swipe.SCREEN)
        HomeActivity.view?.lifted(at)
    }

    private fun draw(x: Float, y: Float, scale: Float, height: Float, alpha: Float = 1f) {
        val leash = app?.leash ?: return
        SurfaceControl.Transaction().use {
            it.setMatrix(leash, scale, 0f, 0f, scale)
                .setPosition(leash, x, y)
                .setWindowCrop(leash, Rect(0, 0, Swipe.SCREEN.toInt(), height.roundToInt()))
                .setAlpha(leash, alpha)
                .apply()
        }
    }

    private fun back() {
        val l = lift; val s = side
        run(if (l == 0f) 0f else Swipe.FLIGHT_MS, { t ->
            val k = 1 - Swipe.outCubic(t); lift = l * k; side = s * k; place()
        }) { finish(false) }
    }

    private fun toFrame() {
        val home = HomeActivity.view; val id = app?.taskId ?: -1; val leash = app?.leash
        val from = Pose.centred(Swipe.size(lift), side); val sd = side
        val to = Pose.of(home?.landing(id, app?.taskInfo?.topActivity?.packageName ?: "") ?: FrameLook.rect(0, 0f))
        picture()
        val foot = leash?.let { Foot(it, home?.frame(id)) }
        run(Swipe.FLIGHT_MS, { t ->
            val k = Swipe.inOut(t)
            if (leash != null) SurfaceControl.Transaction().use {
                from.towards(to, k).put(id, leash, it); foot!!.put(it, Pose.last!!.height, (t * Swipe.FLIGHT_MS - 60f) / 38f); it.apply()
            }
            home?.lifted(sd * (1 - k))
        }) { Pose.last = null; finish(true); main.postDelayed({ foot?.close() }, 300) }
    }

    private fun bring(on: Boolean, ms: Float = Swipe.HUB_MS, ease: (Float) -> Float = Swipe::outCubic, end: () -> Unit = {}) {
        toHub = on; hubMove?.cancel()
        hubMove = ValueAnimator.ofFloat(hub, if (on) 1f else 0f).apply {
            duration = ms.toLong(); setInterpolator { ease(it) }
            addUpdateListener { hub = it.animatedValue as Float; place() }
            addListener(object : AnimatorListenerAdapter() {
                private var cut = false
                override fun onAnimationCancel(a: Animator) { cut = true }
                override fun onAnimationEnd(a: Animator) { if (!cut) end() }
            })
            start()
        }
    }

    private fun showHub() {
        picture()
        val id = app?.taskId ?: -1; val pkg = app?.taskInfo?.topActivity?.packageName ?: ""
        bring(true, Swipe.HUB_LEFT_MS * (1 - hub), Swipe::outQuad) { HomeActivity.view?.run { landing(id, pkg); showHub() }; finish(true) }
    }

    /** The app's last picture, for its Active Frame. */
    private fun picture() {
        val id = app?.taskId ?: return
        work.execute {
            val shot = try { TaskSnapshotManager.getInstance().takeTaskSnapshot(id, true)?.wrapToBitmap() } catch (e: Exception) { Log.w(TAG, "picture", e); null }
            main.post { HomeActivity.view?.picture(id, shot) }
        }
    }

    private fun finish(home: Boolean) {
        val c = controller ?: return stop()
        // One more frame, so home has drawn the frame the card lands on.
        Choreographer.getInstance().postFrameCallback {
            work.execute { c.finish(home); main.post { stop() } }
        }
    }

    private fun stop() {
        if (!running) return
        running = false; ended = true; if (current === this) current = null
        ShellService.bar?.invalidate()
        pace.stop(); hubMove?.cancel()
        HomeActivity.view?.lifted(-1f)
        done()
    }

    private fun run(ms: Float, step: (Float) -> Unit, end: () -> Unit) {
        val clock = Choreographer.getInstance(); var t0 = 0L
        clock.postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(now: Long) {
                if (t0 == 0L) t0 = now - 16_666_667L
                val t = if (ms <= 0f) 1f else ((now - t0) / 1e6f / ms).coerceAtMost(1f)
                step(t)
                if (t < 1f) clock.postFrameCallback(this) else end()
            }
        })
    }

    companion object {
        val work = Executors.newSingleThreadExecutor()
        var current: AppLift? = null; private set
    }
}

/** Counts late frames while a swipe runs, for the log. */
private class Pace : Choreographer.FrameCallback {
    private var last = 0L; private var frames = 0; private var late = 0; private var worst = 0L; private var on = false
    fun start() { if (!on) { on = true; Choreographer.getInstance().postFrameCallback(this) } }
    override fun doFrame(now: Long) {
        if (!on) return
        if (last != 0L) { val d = now - last; frames++; if (d > 25_000_000L) late++; if (d > worst) worst = d }
        last = now
        Choreographer.getInstance().postFrameCallback(this)
    }
    fun stop() { if (on) { on = false; Log.i(TAG, "swipe: $frames frames, $late late, longest ${worst / 1_000_000} ms") } }
}
