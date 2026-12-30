package dev.tenshell.system

import android.app.ActivityManager
import android.app.WindowConfiguration
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log
import android.view.Choreographer
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.IRemoteTransition
import android.window.IRemoteTransitionFinishedCallback
import android.window.RemoteTransition
import android.window.TransitionFilter
import android.window.TransitionInfo
import android.window.WindowAnimationState
import dev.tenshell.home.HomeActivity
import kotlin.math.roundToInt

/** An app left by Back or the End key shrinks into its Active Frame. */
class ToHome(context: Context, private val shell: IBinder) {
    private val main = Handler(Looper.getMainLooper())

    private val moves = object : IRemoteTransition.Stub() {
        override fun startAnimation(token: IBinder, info: TransitionInfo, t: SurfaceControl.Transaction, done: IRemoteTransitionFinishedCallback) { main.post { play(info, t, done) } }
        override fun mergeAnimation(token: IBinder, info: TransitionInfo, t: SurfaceControl.Transaction, into: IBinder, done: IRemoteTransitionFinishedCallback) {
            // Something new begins: what runs is ended, and the new one plays by itself.
            main.post { finishNow?.invoke() }
        }
        override fun takeOverAnimation(token: IBinder, info: TransitionInfo, t: SurfaceControl.Transaction, done: IRemoteTransitionFinishedCallback, states: Array<WindowAnimationState>) {}
        override fun onTransitionConsumed(token: IBinder, aborted: Boolean) {}
    }
    private val remote = RemoteTransition(moves, context.iApplicationThread, "TenShellHome").setFilter(TransitionFilter().apply {
        mNotFlags = WindowManager.TRANSIT_FLAG_KEYGUARD_GOING_AWAY
        mRequirements = arrayOf(
            TransitionFilter.Requirement().apply {
                mActivityType = WindowConfiguration.ACTIVITY_TYPE_HOME
                mTopActivity = ComponentName(context, HomeActivity::class.java)
                mModes = intArrayOf(WindowManager.TRANSIT_OPEN, WindowManager.TRANSIT_TO_FRONT)
            },
            TransitionFilter.Requirement().apply {
                mActivityType = WindowConfiguration.ACTIVITY_TYPE_STANDARD
                mModes = intArrayOf(WindowManager.TRANSIT_CLOSE, WindowManager.TRANSIT_TO_BACK)
            },
        )
    })
    private var finishNow: (() -> Unit)? = null

    init { call(1) }
    fun close() = call(2)

    private fun call(id: Int) {
        val out = Parcel.obtain()
        try {
            out.writeInterfaceToken("com.android.wm.shell.shared.IShellTransitions")
            out.writeTypedObject(remote, 0)
            shell.transact(IBinder.FIRST_CALL_TRANSACTION + id, out, null, IBinder.FLAG_ONEWAY)
        } catch (e: Exception) { Log.w(TAG, "transitions $id", e) } finally { out.recycle() }
    }

    private fun play(info: TransitionInfo, start: SurfaceControl.Transaction, done: IRemoteTransitionFinishedCallback) {
        finishNow?.invoke()
        val home = HomeActivity.view
        val app = info.changes.firstOrNull { (it.mode == WindowManager.TRANSIT_CLOSE || it.mode == WindowManager.TRANSIT_TO_BACK) && it.taskInfo.isApp() }
        val under = info.changes.firstOrNull { it.taskInfo?.activityType == WindowConfiguration.ACTIVITY_TYPE_HOME }
        under?.let { start.show(it.leash).setAlpha(it.leash, 1f) }
        val leash = app?.leash
        if (leash != null) start.setLayer(leash, 10_000).show(leash).setAlpha(leash, 1f)
        start.apply()
        var over = false
        val end = {
            if (!over) {
                over = true; finishNow = null
                home?.lifted(-1f)
                try { done.onTransitionFinished(null, null) } catch (e: Exception) { Log.w(TAG, "to home", e) }
            }
        }
        finishNow = end
        if (leash == null || home == null) { end(); return }
        val to = home.minimise(app.taskInfo!!.taskId)
        val s1 = to.width() / Swipe.SCREEN; val h1 = to.height() / s1
        val clock = Choreographer.getInstance(); var t0 = 0L
        clock.postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(now: Long) {
                if (over) return
                if (t0 == 0L) t0 = now - 8_000_000L
                val t = ((now - t0) / 1e6f / MS).coerceAtMost(1f); val k = Swipe.inOut(t)
                val s = 1 + (s1 - 1) * k
                SurfaceControl.Transaction().use {
                    it.setMatrix(leash, s, 0f, 0f, s).setPosition(leash, to.left * k, to.top * k)
                        .setWindowCrop(leash, Rect(0, 0, 720, (720 + (h1 - 720) * k).roundToInt())).apply()
                }
                if (t < 1f) clock.postFrameCallback(this) else clock.postFrameCallback { end() }
            }
        })
    }

    private fun ActivityManager.RunningTaskInfo?.isApp() = this != null && activityType == WindowConfiguration.ACTIVITY_TYPE_STANDARD

    private companion object { const val MS = 250f }
}
