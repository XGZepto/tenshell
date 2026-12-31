package dev.tenshell.system

import android.app.ActivityManager
import android.app.ActivityTaskManager
import android.app.TaskStackListener
import android.app.WindowConfiguration
import android.content.ComponentName
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import android.view.SurfaceControl
import android.view.WindowManager
import android.window.IRemoteTransition
import android.window.IRemoteTransitionFinishedCallback
import android.window.RemoteTransition
import android.window.TransitionFilter
import android.window.TransitionInfo
import android.window.WindowAnimationState
import android.window.WindowContainerTransaction
import android.window.WindowOrganizer
import dev.tenshell.home.FrameLook
import dev.tenshell.home.HomeActivity
import dev.tenshell.phone.CallActivity
import dev.tenshell.ui.Look
import kotlin.math.roundToInt

/**
 * Window animations, with the navigator's numbers. Apps grow from and shrink into Active Frames or
 * slide over the Hub as cards, and pages slide in from the right. A new animation takes over a running one.
 */
class Moves(private val context: Context, private val shell: IBinder) {
    private val main = Handler(Looper.getMainLooper())
    private val thread = HandlerThread("pages", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val pages = Handler(thread.looper)

    private class Remote(val transition: RemoteTransition)
    private val remotes = listOf(
        remote("pages", pages, TransitionFilter().apply {
            mNotFlags = WindowManager.TRANSIT_FLAG_KEYGUARD_GOING_AWAY
            mTypeSet = TYPES
            mRequirements = arrayOf(need(IN), TransitionFilter.Requirement().apply { mNot = true; mMustBeTask = true; mMustBeIndependent = false })
        }, ::page),
        remote("switch", main, filter(app(IN), app(OUT)), ::open),
        remote("open", main, filter(app(IN), home(OUT)), ::open),
        remote("leave", main, filter(home(IN), app(OUT)), ::leave),
    )

    private fun filter(vararg needs: TransitionFilter.Requirement) = TransitionFilter().apply { mNotFlags = WindowManager.TRANSIT_FLAG_KEYGUARD_GOING_AWAY; mRequirements = arrayOf(*needs) }
    private fun need(modes: IntArray) = TransitionFilter.Requirement().apply { mModes = modes }
    private fun app(modes: IntArray) = need(modes).apply { mActivityType = WindowConfiguration.ACTIVITY_TYPE_STANDARD }
    private fun home(modes: IntArray) = need(modes).apply { mActivityType = WindowConfiguration.ACTIVITY_TYPE_HOME; mTopActivity = ComponentName(context, HomeActivity::class.java) }

    private fun remote(name: String, on: Handler, filter: TransitionFilter, play: (TransitionInfo, SurfaceControl.Transaction, () -> Unit) -> Unit): Remote {
        val stub = object : IRemoteTransition.Stub() {
            override fun startAnimation(token: IBinder, info: TransitionInfo, t: SurfaceControl.Transaction, done: IRemoteTransitionFinishedCallback) {
                on.post {
                    play(info, t) { try { done.onTransitionFinished(null, null) } catch (e: Exception) { Log.w(TAG, name, e) } }
                }
            }
            // A new transition has started, so stop the running animation.
            override fun mergeAnimation(token: IBinder, info: TransitionInfo, t: SurfaceControl.Transaction, into: IBinder, done: IRemoteTransitionFinishedCallback) { on.post { (if (on === main) window else page)?.cut() } }
            override fun takeOverAnimation(token: IBinder, info: TransitionInfo, t: SurfaceControl.Transaction, done: IRemoteTransitionFinishedCallback, states: Array<WindowAnimationState>) {}
            override fun onTransitionConsumed(token: IBinder, aborted: Boolean) {}
        }
        return Remote(RemoteTransition(stub, context.iApplicationThread, "TenShell $name").setFilter(filter))
    }

    // Android keeps the opening app under the new one. On BlackBerry 10, home is under every app.
    private val order = object : TaskStackListener() {
        override fun onTaskMovedToFront(info: ActivityManager.RunningTaskInfo) {
            // Close Quick Settings and the power menu, so they don't cover a new call or alarm.
            context.mainExecutor.execute { ShellService.sheet?.let { if (it.open) it.hide(0f) }; ShellService.power?.aside() }
            // Unlock is skipped too, or home would be placed between it and the app below.
            if (info.isApp() && !info.isCall() && !info.isNothing()) homeUnder(info.taskId)
        }
    }

    private fun homeUnder(id: Int) = AppLift.work.execute {
        try {
            val under = ActivityTaskManager.getInstance().getTasks(30).dropWhile { it.taskId != id }.drop(1).takeWhile { it.activityType != WindowConfiguration.ACTIVITY_TYPE_HOME }.filter { it.isApp() }
            Log.i(TAG, "under $id: ${under.map { it.taskId }}")
            if (under.isNotEmpty()) WindowOrganizer().applyTransaction(WindowContainerTransaction().apply { under.forEach { reorder(it.token, false) } })
        } catch (e: Exception) { Log.w(TAG, "order", e) }
    }

    init {
        remotes.forEach { call(1, it.transition) }
        ActivityTaskManager.getService().registerTaskStackListener(order)
    }

    fun close() {
        remotes.forEach { call(2, it.transition) }
        try { ActivityTaskManager.getService().unregisterTaskStackListener(order) } catch (e: Exception) { Log.w(TAG, "order", e) }
        thread.quitSafely()
    }

    private fun call(id: Int, what: RemoteTransition) {
        val out = Parcel.obtain()
        try {
            out.writeInterfaceToken("com.android.wm.shell.shared.IShellTransitions")
            out.writeTypedObject(what, 0)
            shell.transact(IBinder.FIRST_CALL_TRANSACTION + id, out, null, IBinder.FLAG_ONEWAY)
        } catch (e: Exception) { Log.w(TAG, "transitions $id", e) } finally { out.recycle() }
    }

    // ---- App and Active Frame

    private fun open(info: TransitionInfo, start: SurfaceControl.Transaction, done: () -> Unit) {
        window?.cut()
        val home = HomeActivity.view
        val app = info.changes.firstOrNull { it.mode in IN && it.taskInfo.isApp() }
        val before = info.changes.firstOrNull { it.mode in OUT && it.taskInfo.isApp() }
        val leash = app?.leash
        if (leash == null || home == null) { start.show(main, done); return }
        if (app.taskInfo.isCall()) { start.setLayer(leash, 10_000).show(leash); window = fade(leash, start, true, done); return }
        if (before?.taskInfo.isCall()) { start.setLayer(leash, 9_000).show(leash).setAlpha(leash, 1f).setLayer(before!!.leash, 10_000).show(before.leash); window = fade(before.leash, start, false, done); return }
        val id = app.taskInfo!!.taskId; val pkg = pkg(app.taskInfo!!)
        start.setLayer(leash, 10_000).show(leash).setAlpha(leash, 1f)
        val asCard = before == null && home.atHub
        if (asCard) {
            card = id
            window = Move(main, 268f, start, { t, x ->
                val k = Swipe.outCubic(t / 268f)
                x.setPosition(leash, Swipe.SCREEN * (1 - k), 0f)
                HomeActivity.hub?.dim(.34f * k)
            }) { done(); home.rest() }
            return
        }
        card = -1
        val to = home.frameOf(id, pkg)
        val from = Pose.taken(id) ?: Pose.of(to)
        val foot = if (before == null) Foot(leash, home.frame(pkg)) else null
        val bar = ShellService.bar; bar?.leaving(before?.taskInfo?.let(::pkg).orEmpty()); var up = false
        // Home scrolls to its Active Frames before the app grows.
        window = Move(main, GROW, start, wait = home.sliding(), step = grow@{ ms, x ->
            if (ms < 0f) { x.setAlpha(leash, 0f); return@grow }
            x.setAlpha(leash, 1f)
            val t = (ms / GROW).coerceAtMost(1f)
            val k = if (t < .5f) 4 * t * t * t else 1 - (2 - 2 * t) * (2 - 2 * t) * (2 - 2 * t) / 2
            from.towards(Pose.FULL, k).put(id, leash, x)
            // The status bar draws two frames behind the window, so change its text colour early.
            if (ms > 70f && !up) { up = true; bar?.coming(pkg) }
            foot?.put(x, Pose.last!!.height, 1 - ms / 50f)
            if (before == null) home.leaving(ms)
        }) { seen(leash); foot?.close(); done(); home.rest(); main.postDelayed({ homeUnder(id) }, 50) }
    }

    /** Fades a call screen in or out, because it has no Active Frame to grow from. */
    private fun fade(leash: SurfaceControl, start: SurfaceControl.Transaction, up: Boolean, done: () -> Unit) = Move(main, FADE, start, { ms, x -> (ms / FADE).coerceIn(0f, 1f).let { x.setAlpha(leash, if (up) it else 1 - it) } }) { if (up) seen(leash); done() }

    /** Makes the window visible if its animation was cut short. Android sends no keys to an invisible window. */
    private fun seen(leash: SurfaceControl) { if (leash.isValid) SurfaceControl.Transaction().use { it.setAlpha(leash, 1f).apply() } }

    private fun leave(info: TransitionInfo, start: SurfaceControl.Transaction, done: () -> Unit) {
        window?.cut()
        val home = HomeActivity.view
        val app = info.changes.firstOrNull { it.mode in OUT && it.taskInfo.isApp() }
        info.changes.firstOrNull { it.taskInfo?.activityType == WindowConfiguration.ACTIVITY_TYPE_HOME }?.let { start.show(it.leash).setAlpha(it.leash, 1f) }
        val leash = app?.leash
        // Unlock and FallbackHome are not real apps, so show home without animation.
        if (leash == null || home == null || app.taskInfo.isNothing()) { leash?.let { start.setAlpha(it, 0f) }; start.show(main, done); return }
        if (app.taskInfo.isCall() && info.type == WindowManager.TRANSIT_CLOSE) { start.setLayer(leash, 10_000).show(leash); window = fade(leash, start, false) { done(); home.rest() }; return }
        val id = app.taskInfo!!.taskId
        start.setLayer(leash, 10_000).show(leash).setAlpha(leash, 1f)
        val back = info.type == WindowManager.TRANSIT_CLOSE || info.type == WindowManager.TRANSIT_TO_BACK
        if (back && id == card && home.atHub) {
            card = -1
            window = Move(main, 250f, start, { t, x ->
                val k = Swipe.outCubic(t / 250f)
                x.setPosition(leash, Swipe.SCREEN * k, 0f)
                HomeActivity.hub?.dim(.34f * (1 - k))
            }) { done(); home.rest() }
            return
        }
        card = -1
        if (home.hubNext) {
            // Opening a message in the Hub slides the app off to the right.
            home.hubNext = false; home.showHub()
            window = Move(main, 268f, start, { t, x ->
                val k = Swipe.outCubic(t / 268f)
                x.setPosition(leash, Swipe.SCREEN * k, 0f)
                HomeActivity.hub?.dim(.34f * (1 - k))
            }) { done(); home.rest() }
            return
        }
        val from = Pose.taken(id) ?: Pose.FULL
        val to = Pose.of(home.landing(id, pkg(app.taskInfo!!), lit = true))
        val foot = Foot(leash, home.frame(id)); val ground = ground(info, start)
        var picture = false; val began = SystemClock.uptimeMillis()
        home.refresh(id) { picture = true }
        val bar = ShellService.bar; bar?.leaving(pkg(app.taskInfo!!)); var up = false
        window = Move(main, Swipe.FLIGHT_MS, start, { ms, x ->
            from.towards(to, Swipe.inOut((ms / Swipe.FLIGHT_MS).coerceAtMost(1f))).put(id, leash, x)
            if (ms > 20f && !up) { up = true; bar?.coming("") }
            foot.put(x, Pose.last!!.height, (ms - 60f) / 38f)
        }, until = { picture || SystemClock.uptimeMillis() - began > 400 }) { home.rest(); done(); main.postDelayed({ foot.close(); ground?.let { g -> SurfaceControl.Transaction().use { it.remove(g).apply() } } }, 100) }
    }

    /** A wallpaper layer at the back, in case home has not drawn yet after fast key presses. */
    private fun ground(info: TransitionInfo, start: SurfaceControl.Transaction): SurfaceControl? {
        val picture = Look.wallpaper?.takeIf { it.config == Bitmap.Config.HARDWARE } ?: return null
        val sc = SurfaceControl.Builder().setName("wallpaper").setParent(info.getRoot(0).leash).setBLASTLayer().setCallsite("Moves").build()
        val buffer = picture.hardwareBuffer
        start.setBuffer(sc, buffer).setMatrix(sc, 720f / picture.width, 0f, 0f, 720f / picture.height).setLayer(sc, -1).show(sc)
        return sc
    }

    // ---- Pages inside an app

    private fun page(info: TransitionInfo, start: SurfaceControl.Transaction, done: () -> Unit) {
        page?.cut()
        val came = info.changes.firstOrNull { it.mode in IN }; val went = info.changes.firstOrNull { it.mode in OUT }
        val back = info.type == WindowManager.TRANSIT_CLOSE || info.type == WindowManager.TRANSIT_TO_BACK
        val top = if (back) went else came; val under = if (back) came else went
        for (c in info.changes) start.show(c.leash).setAlpha(c.leash, 1f).setPosition(c.leash, (c.endAbsBounds.left - info.offset(c).x).toFloat(), (c.endAbsBounds.top - info.offset(c).y).toFloat())
        if (top == null || top.hasFlags(TransitionInfo.FLAG_TRANSLUCENT) || under == null) {
            // A translucent or single page fades in and out like a dialog.
            val leash = top?.leash ?: under?.leash
            if (leash == null) { start.show(pages, done); return }
            start.setLayer(leash, 10_000)
            page = Move(pages, 150f, start, { ms, x -> (ms / 150f).coerceAtMost(1f).let { x.setAlpha(leash, if (back) 1 - it else it) } }) { if (!back) seen(leash); done() }
            return
        }
        val night = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val ground = SurfaceControl.Builder().setName("page ground").setColorLayer().setParent(info.getRoot(0).leash).setCallsite("Moves").build()
        val tone = Color.valueOf(if (night) Color.BLACK else Color.WHITE)
        start.setLayer(ground, 9_998).setColor(ground, floatArrayOf(tone.red(), tone.green(), tone.blue())).setCrop(ground, Rect(0, 0, 720, 720)).show(ground)
            .setLayer(under.leash, 9_999).setLayer(top.leash, 10_000)
        val ms = if (back) BACK else PUSH
        page = Move(pages, ms, start, { t, x ->
            val k = Swipe.outCubic((t / ms).coerceAtMost(1f)); val at = Swipe.SCREEN * if (back) k else 1 - k
            x.setPosition(top.leash, at, 0f).setAlpha(under.leash, .3f + .7f * at / Swipe.SCREEN)
        }) { SurfaceControl.Transaction().use { it.remove(ground).apply() }; seen(if (back) under.leash else top.leash); done() }
    }

    private fun TransitionInfo.offset(c: TransitionInfo.Change) = getRoot(0).offset.takeIf { c.parent == null } ?: android.graphics.Point(c.endAbsBounds.left - c.endRelOffset.x, c.endAbsBounds.top - c.endRelOffset.y)

    private fun pkg(t: ActivityManager.RunningTaskInfo) = Own.id(t.topActivity ?: t.baseIntent.component)
    private fun ActivityManager.RunningTaskInfo?.isCall() = this != null && (topActivity ?: baseIntent.component)?.className == CallActivity::class.java.name
    private fun ActivityManager.RunningTaskInfo?.isNothing() = (this?.topActivity ?: this?.baseIntent?.component)?.className.let { it == Unlock::class.java.name || it?.endsWith(".FallbackHome") == true }
    private fun ActivityManager.RunningTaskInfo?.isApp() = this != null && activityType == WindowConfiguration.ACTIVITY_TYPE_STANDARD

    companion object {
        /** True when the app in front is a card over the Hub. */
        val overHub get() = card != -1 && HomeActivity.view?.atHub == true && !HomeActivity.inFront
        fun landed() { card = -1; HomeActivity.view?.rest() }
        private val IN = intArrayOf(WindowManager.TRANSIT_OPEN, WindowManager.TRANSIT_TO_FRONT)
        private val OUT = intArrayOf(WindowManager.TRANSIT_CLOSE, WindowManager.TRANSIT_TO_BACK)
        private val TYPES = IN + OUT
        private const val FADE = 150f
        private const val GROW = 250f       // ms
        private const val PUSH = 310f; private const val BACK = 260f
        private var window: Move? = null; private var page: Move? = null
        private var card = -1               // Task id of the card over the Hub.
    }
}

/** Applies Android's start transaction and waits for the commit. Finishing sooner can leave a window hidden. */
private fun SurfaceControl.Transaction.show(on: Handler, then: () -> Unit) { addTransactionCommittedListener({ on.post(it) }) { then() }; apply() }

/** One animation in milliseconds. The first step is applied with the start transaction, then timing begins. */
private class Move(on: Handler, private val ms: Float, start: SurfaceControl.Transaction, private val step: (Float, SurfaceControl.Transaction) -> Unit, private val until: () -> Boolean = { true }, private val wait: Float = 0f, private val end: () -> Unit) : Choreographer.FrameCallback {
    private val clock = Choreographer.getInstance()
    private var t0 = 0L
    private var over = false; private var there = false

    init {
        check(on.looper.isCurrentThread)
        step(-wait, start)
        start.show(on) { there = true; if (over) end() else clock.postFrameCallback(this) }
    }

    override fun doFrame(now: Long) {
        if (over) return
        if (t0 == 0L) t0 = now - 8_000_000L
        val t = (now - t0) / 1e6f - wait
        SurfaceControl.Transaction().use { step(t.coerceAtMost(ms), it); it.apply() }
        if (t < ms || !until()) clock.postFrameCallback(this) else { clock.postFrameCallback { if (!over) { over = true; Pose.last = null; end() } } }
    }

    fun cut() { if (!over) { over = true; if (there) end() } }
}

/** The position and size of an app window between full screen and its Active Frame. */
class Pose(val scale: Float, val x: Float, val y: Float, val top: Float, val height: Float) {
    fun towards(to: Pose, k: Float) = Pose(scale + (to.scale - scale) * k, x + (to.x - x) * k, y + (to.y - y) * k, top + (to.top - top) * k, height + (to.height - height) * k)

    fun put(id: Int, leash: SurfaceControl, t: SurfaceControl.Transaction) {
        t.setMatrix(leash, scale, 0f, 0f, scale).setPosition(leash, x, y - top * scale)
            .setWindowCrop(leash, Rect(0, top.roundToInt(), 720, (top + height).roundToInt()))
        last = this; task = id; at = SystemClock.uptimeMillis()
    }

    companion object {
        fun centred(size: Float, side: Float) = (Swipe.SCREEN - size).let { Pose(size / Swipe.SCREEN, it / 2 + side, it / 2, 0f, Swipe.SCREEN) }
        val FULL = Pose(1f, 0f, 0f, 0f, 720f)
        /** The app's status bar area is cropped out of its Active Frame. */
        fun of(r: RectF) = (r.width() / 720f).let { Pose(it, r.left, r.top, FrameLook.BAR, r.height() / it) }
        var last: Pose? = null
        private var task = -1; private var at = 0L
        /** The last pose of task [id], if it was set within the last 200 ms. */
        fun taken(id: Int) = last?.takeIf { task == id && SystemClock.uptimeMillis() - at < 200 }
    }
}

/** The Active Frame's name strip, attached to the bottom of the moving window. */
class Foot(leash: SurfaceControl, frame: dev.tenshell.home.Frame?) {
    private val high = (FrameLook.FOOT * 720f / FrameLook.WIDE).roundToInt()
    private val sc = SurfaceControl.Builder().setName("frame foot").setParent(leash).setBufferSize(720, high).setFormat(PixelFormat.TRANSLUCENT).setCallsite("Foot").build()
    private val surface = Surface(sc)

    init {
        val c = surface.lockHardwareCanvas()
        c.drawColor(0, android.graphics.PorterDuff.Mode.CLEAR)
        c.scale(720f / FrameLook.WIDE, 720f / FrameLook.WIDE)
        FrameLook.foot(c, 0f, 0f, frame?.name ?: "", frame?.icon, 1f, false)
        surface.unlockCanvasAndPost(c)
    }

    fun put(t: SurfaceControl.Transaction, height: Float, alpha: Float) {
        t.setLayer(sc, Int.MAX_VALUE).setPosition(sc, 0f, FrameLook.BAR + height - high).setAlpha(sc, alpha.coerceIn(0f, 1f)).show(sc)
    }

    fun close() { SurfaceControl.Transaction().use { it.remove(sc).apply() }; surface.release() }
}
