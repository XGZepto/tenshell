package dev.tenshell.system

import android.app.ActivityOptions
import android.graphics.Rect
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Choreographer
import android.view.IRemoteAnimationFinishedCallback
import android.view.IRemoteAnimationRunner
import android.view.RemoteAnimationAdapter
import android.view.RemoteAnimationTarget
import android.view.SurfaceControl
import dev.tenshell.home.HomeActivity
import kotlin.math.roundToInt

/** How an app comes in: grown out of its Active Frame, or as a card from the right over the Hub. */
object Opening {
    private val main = Handler(Looper.getMainLooper())
    private const val W = 720f

    fun grow(from: RectF): Bundle = options(250) { t, leash, x ->
        val k = if (t < .5f) 4 * t * t * t else 1 - (2 - 2 * t) * (2 - 2 * t) * (2 - 2 * t) / 2
        val s0 = from.width() / W; val s = s0 + (1 - s0) * k
        val h0 = from.height() / s0
        x.setMatrix(leash, s, 0f, 0f, s).setPosition(leash, from.left * (1 - k), from.top * (1 - k))
            .setWindowCrop(leash, Rect(0, 0, W.toInt(), (h0 + (W - h0) * k).roundToInt()))
        HomeActivity.view?.leaving(k)
    }

    fun card(): Bundle = options(268) { t, leash, x ->
        val k = Swipe.outCubic(t)
        x.setPosition(leash, W * (1 - k), 0f)
        HomeActivity.hub?.dim(.34f * k)
    }

    private fun options(ms: Long, step: (Float, SurfaceControl, SurfaceControl.Transaction) -> Unit): Bundle {
        val runner = object : IRemoteAnimationRunner.Stub() {
            override fun onAnimationStart(transit: Int, apps: Array<RemoteAnimationTarget>, wallpapers: Array<RemoteAnimationTarget>, others: Array<RemoteAnimationTarget>, done: IRemoteAnimationFinishedCallback) {
                main.post { play(apps, ms, step) { try { done.onAnimationFinished() } catch (e: Exception) { Log.w(TAG, "opening", e) } } }
            }
            override fun onAnimationCancelled() { main.post { settle() } }
        }
        return ActivityOptions.makeRemoteAnimation(RemoteAnimationAdapter(runner, ms, 0)).toBundle()
    }

    private fun play(apps: Array<RemoteAnimationTarget>, ms: Long, step: (Float, SurfaceControl, SurfaceControl.Transaction) -> Unit, end: () -> Unit) {
        val leash = apps.firstOrNull { it.mode == RemoteAnimationTarget.MODE_OPENING }?.leash
        if (leash == null) { end(); settle(); return }
        val clock = Choreographer.getInstance(); var t0 = 0L
        fun frame(t: Float) = SurfaceControl.Transaction().use { x ->
            step(t, leash, x)
            x.setAlpha(leash, 1f).show(leash).apply()
        }
        frame(0f)
        clock.postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(now: Long) {
                if (t0 == 0L) t0 = now
                val t = ((now - t0) / 1e6f / ms).coerceAtMost(1f)
                frame(t)
                if (t < 1f) clock.postFrameCallback(this) else { end(); settle() }
            }
        })
    }

    private fun settle() { main.postDelayed({ HomeActivity.view?.leaving(0f); HomeActivity.hub?.dim(0f) }, 60) }
}
