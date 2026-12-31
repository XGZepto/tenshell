package dev.tenshell.home

import dev.tenshell.system.Own

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Process
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.PathInterpolator
import android.window.SplashScreen
import dev.tenshell.system.AppLift
import dev.tenshell.system.Drawn
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look
import dev.tenshell.ui.early
import dev.tenshell.ui.Scroll
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Home: the Hub at the left, the Active Frames, the pages of apps. Panes at -1, 0, 1...
 * The Hub never moves; the rest slides off it as one.
 */
class HomeView(context: Context) : View(context) {
    private inner class App(val info: LauncherActivityInfo, val icon: Bitmap, val name: String) {
        /** Its name under the icon, over two lines if it needs them. */
        val lines by lazy {
            val n = label.breakText(name, true, 130f, null); val cut = if (n >= name.length) -1 else name.lastIndexOf(' ', n)
            fun short(t: String) = TextUtils.ellipsize(t, label, 130f, TextUtils.TruncateAt.END)
            if (cut <= 0) listOf(short(name)) else listOf<CharSequence>(name.take(cut), short(name.drop(cut + 1)))
        }
    }

    private val tasks = Tasks(context)
    private var apps = listOf<App>()
    private var frames = listOf<Frame>()
    private var pane = 1f
    private var side = -1f              // home's shift under a lifted app; -1: nothing is lifted
    private var landingId = -1
    private var landedAt = 0L

    private val pages get() = (apps.size + PER_PAGE - 1) / PER_PAGE
    private val lastPane get() = maxOf(1, pages)

    private val label = Look.text(24f, Look.regular, Color.WHITE, Paint.Align.CENTER).apply { setShadowLayer(3f, 0f, 1f, 0xC0000000.toInt()) }
    private val strip = Look.text(28f, Look.regular, 0xFF262626.toInt())
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val wall = Paint().apply { shader = LinearGradient(0f, 0f, 0f, H, 0xFF14232E.toInt(), 0xFF05080B.toInt(), Shader.TileMode.CLAMP) }
    private val shade = Paint().apply { shader = LinearGradient(-16f, 0f, 0f, 0f, 0, 0x45000000, Shader.TileMode.CLAMP) }

    init { isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false }
    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e) { c, k -> (context as HomeActivity).onKeyDown(c, k) }

    // ---- what is on it

    fun loadApps() = AppLift.work.execute {
        val list = context.getSystemService(LauncherApps::class.java).getActivityList(null, Process.myUserHandle())
            .filter { !Own.hidden(context, it.componentName.packageName) }
            .map { App(it, bitmap(it), it.label.toString()) }.sortedBy { it.name.lowercase() }
        post { apps = list; frames.forEach(::dressed); invalidate() }
    }

    private fun bitmap(info: LauncherActivityInfo): Bitmap {
        Look.appIcon(Own.picture(Own.id(info.componentName)))?.let { return if (info.componentName.packageName == "org.lineageos.etar") today(it) else it }
        val b = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888)
        info.getIcon(320).apply { setBounds(0, 0, ICON, ICON) }.draw(Canvas(b))
        return b.copy(Bitmap.Config.HARDWARE, false)
    }

    /** The original Calendar icon is a blank page: the day goes on it. */
    private fun today(page: Bitmap): Bitmap {
        val b = Bitmap.createBitmap(156, 156, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawBitmap(page.copy(Bitmap.Config.ARGB_8888, false), null, Rect(0, 0, 156, 156), Paint(Paint.FILTER_BITMAP_FLAG))
        day = LocalDate.now()
        c.drawText("${day.dayOfMonth}", 78f, 126f, Look.text(84f, Look.regular, 0xFF262626.toInt(), Paint.Align.CENTER))
        c.drawText(day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, resources.configuration.locales[0]).uppercase(), 78f, 35f, Look.text(24f, Look.semibold, Color.WHITE, Paint.Align.CENTER))
        return b.copy(Bitmap.Config.HARDWARE, false)
    }
    private var day: LocalDate = LocalDate.now()

    /** Frames keep their places: a new app goes last, one opened again stays where it was. */
    fun loadFrames(then: () -> Unit = {}) {
        if (day != LocalDate.now()) { day = LocalDate.now(); loadApps() }
        val known = frames
        AppLift.work.execute { val list = tasks.load(known); post { settleFrames(list); then(); invalidate() } }
    }

    private fun settleFrames(all: List<Frame>) {
        val open = all.filter { it.taskId !in closed }; closed.retainAll(all.map { it.taskId }.toSet())
        recent = open.map { it.taskId }
        val kept = frames.mapNotNull { old -> open.firstOrNull { it.taskId == old.taskId || (old.taskId < 0 && it.packageName == old.packageName) } }
        frames = (kept + open.filter { it !in kept }.sortedBy { it.taskId }).distinctBy { it.taskId }.onEach(::dressed)
        slip.end = reach()
        if (slip.at > slip.end) slip.to(slip.end)
        if (lit >= frames.size && on == On.FRAMES) lit = frames.size - 1
    }
    private fun dressed(f: Frame) { if (f.icon == null) f.icon = apps.firstOrNull { Own.id(it.info.componentName) == Own.main(f.packageName) }?.icon }
    private var recent = listOf<Int>()
    private val slip = Scroll()

    fun picture(id: Int, shot: Bitmap?) { frames.firstOrNull { it.taskId == id }?.let { if (shot != null) it.picture = shot; invalidate() } }

    // ---- an app lifted off it

    fun lifted(shift: Float, up: Float = 0f) { if (shift >= 0f) peek(up) else peekOut(); if (side != shift) { side = shift; place() } }

    /** What came in, at the left while something is held up: an icon and a count for each app. */
    private var stacks = listOf<Pair<String, Int>>()
    private var peek = 0f
    private var out: ValueAnimator? = null
    private fun peek(up: Float) { out?.cancel(); out = null; if (peek == 0f && up > 0f) stacks = HomeActivity.hub?.stacks ?: emptyList(); if (peek != up) { peek = up; invalidate() } }
    private fun peekOut() {
        if (peek == 0f || out != null) return
        out = ValueAnimator.ofFloat(peek, 0f).apply { duration = 75; addUpdateListener { peek = it.animatedValue as Float; invalidate() }; start() }
    }
    private val counts = Look.text(30f, Look.semibold, 0xFFF5F5F5.toInt(), Paint.Align.CENTER)
    private fun column(c: Canvas) {
        if (peek <= 0f || stacks.isEmpty()) return
        val x = 65f - 110f * (1 - peek); var y = (H - 130f * stacks.size) / 2
        for ((icon, n) in stacks) { Look.icon(c, icon, x, y + 27f, 60f, Color.WHITE); c.drawText("$n", x, y + 100f, counts); y += 130f }
    }

    // ---- home itself held up: its pages grow small about a point over their middle, the dock goes

    private var small = 0f
    private var held = false
    private var dockOut = 0f
    private var dockMove: ValueAnimator? = null
    private var grow: ValueAnimator? = null
    private var liftFrom = 0f

    fun liftStart() { settle?.cancel(); grow?.cancel(); held = true; dragging = false; drop(); on = On.NONE; liftFrom = pane.roundToInt().toFloat(); if (!atHub) dock(1f, 200) }

    fun held(up: Float, right: Float) {
        if (liftFrom < 0f) { pane = -1f + 122f / 720f * up; HomeActivity.hub?.shade(true) } else { small = up; if (right > 0f || side > 0f) side = if (right > 0f) right else -1f }
        if (up > 0f && held) peek(if (liftFrom < 0f) 1f else up)
        place()
    }

    private fun dock(to: Float, ms: Long, wait: Long = 0) {
        dockMove?.cancel()
        dockMove = ValueAnimator.ofFloat(dockOut, to).apply { duration = ms; startDelay = wait; addUpdateListener { dockOut = it.animatedValue as Float; invalidate() }; start() }
    }

    fun liftToHub() { small = 0f; side = -1f; dockMove?.cancel(); dockOut = 0f; held = false; peekOut(); showHub() }

    /** Let go: on to the frames, or back to full size where it was. */
    fun liftEnd(goes: Boolean, slid: Boolean, dx: Float, end: () -> Unit) {
        if (liftFrom >= 0f) peekOut()
        val rest = { held = false; small = 0f; side = -1f; HomeActivity.hub?.shade(false); peekOut(); place(); end() }
        if (liftFrom < 0f) {
            val from = pane; val to = if (goes) 0f else -1f
            run(if (goes) 190 else 60, { t -> pane = from + (to - from) * if (goes) kotlin.math.sin(t * Math.PI.toFloat() / 2) else Swipe.outQuad(t); place() }, 0, rest)
            return
        }
        val grid = liftFrom >= 1f; var wait = if (grid && (slid || goes)) 200L else 0L
        var ms = if (slid && goes) 336f else maxOf(120f, 336f * Math.pow(small.toDouble(), .3).toFloat())
        if (grid && goes) { if (dx < 40f) { wait = 180; ms = 320f }; slide(0f, 180) }
        val from = small
        dock(0f, (ms * .62f).toLong(), wait + (ms * .38f).toLong())
        run(ms.toLong(), { t -> small = from * (1 - Swipe.inOut(t)); place() }, wait, rest)
    }

    private fun run(ms: Long, step: (Float) -> Unit, wait: Long, end: () -> Unit) {
        grow?.cancel()
        grow = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ms; startDelay = wait; interpolator = null
            addUpdateListener { step(it.animatedFraction) }
            addListener(object : AnimatorListenerAdapter() {
                private var cut = false
                override fun onAnimationCancel(a: Animator) { cut = true }
                override fun onAnimationEnd(a: Animator) { if (!cut) end() }
            })
            start()
        }
    }

    /** An app on its way to its frame; where that is. By a key it is lit once it is there. */
    fun landing(id: Int, pkg: String = "", lit: Boolean = false): RectF {
        settle?.cancel(); pane = 0f; leaving = -1f
        landingId = id; landedAt = SystemClock.uptimeMillis()
        val n = place(id, pkg)
        show(n)
        on = if (lit) On.FRAMES else On.NONE; this.lit = n
        place()
        return frameRect(n)
    }

    /** The frame of an app, a new one at the end if it has none yet. */
    private fun place(id: Int, pkg: String): Int {
        val n = frames.indexOfFirst { it.taskId == id }.let { if (it >= 0) it else frames.indexOfFirst { f -> pkg != "" && f.packageName == pkg } }
        if (n >= 0) return n
        frames = frames + Frame(id, apps.firstOrNull { Own.id(it.info.componentName) == Own.main(pkg) }?.name ?: "", pkg, null).also(::dressed)
        slip.end = reach()
        loadFrames()
        return frames.size - 1
    }

    fun frame(id: Int) = frames.firstOrNull { it.taskId == id }
    fun frame(pkg: String) = frames.firstOrNull { it.packageName == pkg }
    fun frameOf(id: Int, pkg: String): RectF { val n = place(id, pkg); show(n); return frameRect(n) }

    /** The app's last picture, as Android took it when it went. */
    fun refresh(id: Int, then: () -> Unit) = AppLift.work.execute {
        val b = tasks.picture(id)
        post { if (b != null) frame(id)?.picture = b; invalidate(); post(then) }
    }

    /** A movement is over: everything stands in its place. */
    fun rest() { leaving = -1f; HomeActivity.hub?.dim(0f); invalidate() }

    private fun show(n: Int) {
        val y = n / 2 * 273f
        if (y < slip.at) slip.to(y) else if (y > slip.at + 273f) slip.to(y - 273f)
    }

    /** The next app that is left goes off the Hub. */
    var hubNext
        get() = SystemClock.uptimeMillis() - hubAsked < 1000
        set(yes) { hubAsked = if (yes) SystemClock.uptimeMillis() else -5000 }
    private var hubAsked = -5000L
    /** To the Hub from wherever one is: home itself, or an app that is about to be left or just was. */
    fun hubFrom(front: Boolean) { if (front || SystemClock.uptimeMillis() - landedAt < 600) { hubNext = false; if (!atHub) toHubNow() } else { hubNext = true; postDelayed({ if (hubAsked >= 0) { hubNext = false; if (!atHub) toHubNow() } }, 500) } }
    fun toHubNow() { slide(-1f) }
    fun showHub() { pane = -1f; place() }

    /** The Hub's own drag, pulling home back in from the right. */
    fun pull(dx: Float) { settle?.cancel(); pane = (-1f - dx / W).coerceIn(-1f, 0f); place() }
    fun letGo(speed: Float) = slide(if (speed < -300 || (speed < 300 && pane > -.5f)) 0f else -1f)

    /** Home stands beside the Hub: it moves as one, and nothing on it is drawn again. */
    /** The keys go to what is in front. */
    var toHub: (Boolean) -> Unit = {}
    private var there = false
    private fun place() { if (atHub != there) { there = atHub; toHub(there); if (there) dev.tenshell.system.ShellService.preview?.aside() }; if (side > 0f) HomeActivity.hub?.shade(true) else if (!held) HomeActivity.hub?.shade(false); translationX = when { side > 0f -> side; pane < 0f && side < 0f -> -pane * W; else -> 0f }; invalidate() }

    private var leaving = -1f
    /** An app grows out of its frame since [ms]: the others shrink away to the middle, the dock sinks. */
    fun leaving(ms: Float) { if (leaving != ms) { leaving = ms; invalidate() } }

    val atHub get() = pane < -.5f
    /** The End key, on home already: from the Hub or an app page to the frames, lit. */
    fun goHome() { if (pane != 0f) { light(); slide(0f) } }

    /** Back: the page before; on the frames it closes the lit app. */
    fun back() {
        when {
            on == On.DOCK && foot.entered -> { foot.entered = false; invalidate() }
            pane < 0f -> { light(); slide(0f) }
            pane.roundToInt() > 1 -> slide(pane.roundToInt() - 1f)
            pane > 0f -> { light(); slide(0f) }
            on == On.FRAMES && lit in frames.indices -> close(lit)
        }
    }

    /** How far the frames scroll: until the last row stands clear of the dock. */
    private fun reach() = maxOf(0f, (frames.size + 1) / 2 * FrameLook.PITCH - 581f)

    // A closed frame shrinks away to its top edge; then the ones after it move up, as BB10's.
    private var going: Frame? = null
    private var goingAt = 0L; private var goingFrom = RectF(); private var goingLit = false
    private var were = mapOf<Frame, RectF>()
    private val closed = HashSet<Int>()

    private fun close(n: Int) {
        val f = frames.getOrNull(n) ?: return
        val held = on == On.FRAMES && lit == n
        were = frames.withIndex().associate { (i, a) -> a to frameRect(i) }
        going = f; goingFrom = were.getValue(f); goingLit = held; goingAt = SystemClock.uptimeMillis() + if (held) 100 else 0
        closed += f.taskId; frames = frames - f; slip.end = reach()
        if (on == On.FRAMES) { lit = maxOf(0, n - 1); if (frames.isEmpty()) light() else show(lit) }
        if (slip.at > slip.end) slip.to(slip.end)
        AppLift.work.execute { tasks.close(f.taskId) }
        invalidate()
    }

    private fun frameRect(n: Int): RectF {
        val to = FrameLook.rect(n, slip.at); val f = frames.getOrNull(n)
        val from = (if (f == null) null else were[f]) ?: return to
        val t = (SystemClock.uptimeMillis() - goingAt - 180) / 139f
        if (t >= 1f) return to
        val k = Swipe.inOut(t.coerceAtLeast(0f))
        return RectF(from.left + (to.left - from.left) * k, from.top + (to.top - from.top) * k, from.right + (to.right - from.right) * k, from.bottom + (to.bottom - from.bottom) * k)
    }

    private fun leavingFrame(c: Canvas) {
        val f = going ?: return
        val t = (SystemClock.uptimeMillis() - goingAt) / 148f
        if (t < 0f) FrameLook.draw(c, goingFrom, f, .46f - .8f * t, 1f, true)
        else if (t < 1f) {
            val k = 1 - t * t
            c.save(); c.scale(k, k, goingFrom.centerX(), goingFrom.top); FrameLook.draw(c, goingFrom, f, (if (goingLit) .46f else 1f) * (1 - .8f * t), 0f, false); c.restore()
        }
        if (SystemClock.uptimeMillis() - goingAt < if (frames.isEmpty()) 217 else 340) postInvalidateOnAnimation() else { going = null; were = emptyMap(); invalidate() }
    }

    /** No app open: the day. */
    private val today = Look.text(86f, Look.regular, 0x59FFFFFF, Paint.Align.CENTER)

    // ---- the trackpad's highlight

    private enum class On { NONE, FRAMES, APPS, DOCK }
    private var on = On.NONE
    private var lit = 0

    private fun light() { if (frames.isEmpty()) { on = On.DOCK; foot.at = 1; foot.entered = false } else on = On.FRAMES; lit = 0; slip.to(0f) }

    fun key(code: Int): Boolean {
        val page = pane.roundToInt()
        val count = if (page == 0) frames.size else (apps.size - (page - 1) * PER_PAGE).coerceIn(0, PER_PAGE)
        val cols = if (page == 0) 2 else COLS
        if (on == On.NONE || on != On.DOCK && (on == On.FRAMES) != (page == 0)) {
            if (code !in ARROWS && code !in PRESS) return false
            on = if (count == 0) On.DOCK else if (page == 0) On.FRAMES else On.APPS
            lit = 0; foot.at = 1; foot.entered = false
            invalidate(); return true
        }
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> when {
                on == On.DOCK -> if (foot.entered) slide(maxOf(-1f, page - 1f), 180) else foot.at = maxOf(0, foot.at - 1)
                lit % cols > 0 -> lit--
                page > 0 -> { slide(page - 1f, 180); if (page == 1) light() else lit += COLS - 1 }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> when {
                on == On.DOCK -> if (foot.entered) slide(minOf(lastPane.toFloat(), page + 1f), 180) else foot.at = minOf(2, foot.at + 1)
                lit % cols < cols - 1 && lit + 1 < count -> lit++
                page < lastPane -> { slide(page + 1f, 180); on = On.APPS; lit = if (page == 0) 0 else lit / COLS * COLS; lit = lit.coerceAtMost((apps.size - page * PER_PAGE - 1).coerceIn(0, PER_PAGE - 1)) }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (on != On.DOCK) { if (lit + cols < count) lit += cols else if (lit / cols < (count - 1) / cols) lit = count - 1 else {
                val x = if (page == 0) frameRect(lit).centerX() else 90f + 135f * (lit % COLS)
                foot.at = foot.nearest(x); foot.entered = false; on = On.DOCK
            } }
            KeyEvent.KEYCODE_DPAD_UP -> if (on == On.DOCK) {
                val x = foot.x(foot.at); foot.entered = false; val last = (count - 1) / cols * cols
                if (count > 0) { on = if (page == 0) On.FRAMES else On.APPS; lit = (last until count).minBy { abs((if (page == 0) frameRect(it).centerX() else 90f + 135f * (it % COLS)) - x) } }
            } else if (lit >= cols) lit -= cols
            KeyEvent.KEYCODE_DEL -> if (on == On.FRAMES) close(lit)
            in PRESS -> when (on) {
                On.FRAMES -> openFrame(lit)
                On.APPS -> apps.getOrNull((page - 1) * PER_PAGE + lit)?.let(::open)
                On.DOCK -> when (foot.at) { 0 -> { on = On.NONE; slide(-1f) }; 2 -> { on = On.NONE; camera() }; else -> foot.entered = !foot.entered }
                else -> {}
            }
            else -> return false
        }
        if (on == On.FRAMES) show(lit)
        invalidate()
        return true
    }

    private val foot = Dock()
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun highlight(c: Canvas, r: RectF) {
        glow.style = Paint.Style.FILL; glow.color = 0xB3087099.toInt(); c.drawRect(r, glow)
        glow.style = Paint.Style.STROKE; glow.strokeWidth = 1f; glow.color = 0xBF398CAD.toInt(); c.drawRect(r, glow)
    }

    // ---- drawing

    override fun onDraw(c: Canvas) {
        if (slip.step(dev.tenshell.system.Below.frame())) postInvalidateOnAnimation()
        val up = side >= 0f && landingId < 0 && !held
        if (translationX > 0f && translationX < W) c.drawRect(-16f, 0f, 0f, H, shade)
        val picture = Look.wallpaper
        if (picture != null) { box.set(0f, 0f, W, H); c.drawBitmap(picture, null, box, image) } else c.drawRect(0f, 0f, W, H, wall)
        if (!up) {
            c.save()
            val gone = (leaving.coerceAtLeast(0f) / 148f).let { it * it }.coerceAtMost(1f)
            if (gone < 1f) { if (small > 0f) c.scale(1 - .318f * small, 1 - .318f * small, 360f, 244.5f) else c.scale(1 - gone, 1 - gone, W / 2, H / 2); panes(c) }
            c.restore()
            val sunk = ((leaving - 50f) / 100f).coerceIn(0f, 1f); val rise = 1 - ((SystemClock.uptimeMillis() - landedAt - 50f) / 108f).coerceIn(0f, 1f)
            c.save(); c.translate(0f, 108f * maxOf(dockOut, sunk * sunk, if (landingId < 0) 0f else rise * rise)); dock(c); c.restore()
        }
        column(c)
        if (landedAt != 0L && SystemClock.uptimeMillis() - landedAt < 460) postInvalidateOnAnimation()
        else if (side < 0f) landingId = -1
    }

    private fun panes(c: Canvas) {
        val p = pane.coerceAtLeast(0f)
        for (i in 0..lastPane) {
            val away = i - p
            if (abs(away) >= 1f) continue
            // The page the finger holds goes with it; Active Frames lie under, at 0.7 of the way.
            val under = i == 0
            val x = away * W * if (under) .7f else 1f
            val alpha = if (under) 1 - abs(away) else 1f
            if (alpha < 1f) c.saveLayerAlpha(0f, 0f, W, H, (alpha * 255).roundToInt()) else c.save()
            c.translate(x, 0f)
            if (under) frames(c) else grid(c, i - 1)
            c.restore()
        }
    }

    private fun grid(c: Canvas, page: Int) {
        val now = pane.roundToInt() == page + 1
        for (n in 0 until PER_PAGE) {
            val a = apps.getOrNull(page * PER_PAGE + n) ?: return
            val x = 90f + 135f * (n % COLS); val y = 121f + 179f * (n / COLS)
            if (now && on == On.APPS && n == lit) { box.set(x - 65f, y - 57f, x + 65f, y + 92f); highlight(c, box) }
            box.set(x - ICON / 2f, y - ICON / 2f, x + ICON / 2f, y + ICON / 2f); c.drawBitmap(a.icon, null, box, image)
            for ((k, t) in a.lines.withIndex()) c.drawText(t, 0, t.length, x, y + 79f + 26f * k, label)
        }
    }

    private val box = RectF()
    private val fade = Paint().apply { shader = LinearGradient(0f, H - 108f, 0f, H - 70f, 0, 0xFF000000.toInt(), Shader.TileMode.CLAMP); xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    private val fadeTop = Paint().apply { shader = LinearGradient(0f, 10f, 0f, 49f, 0xFF000000.toInt(), 0, Shader.TileMode.CLAMP); xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT) }
    private fun frames(c: Canvas) {
        val age = SystemClock.uptimeMillis() - landedAt
        if (frames.isEmpty() && going == null) { c.drawText(DateFormat.format(DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEMMMd"), System.currentTimeMillis()).toString(), W / 2, 167f, today); return }
        val long = slip.end > 0f || slip.at != 0f || going != null
        if (long) c.saveLayer(0f, 0f, W, H, null)
        for ((n, f) in frames.withIndex()) {
            val r = frameRect(n)
            if (r.bottom < 0f || r.top > H) continue
            val seen = if (landingId < 0) 1f else if (f.taskId == landingId) (if (side < 0f && age > 139 || moved) 1f else 0f) else ((age - 98) / 55f).coerceIn(0f, 1f)
            if (seen <= 0f) continue
            FrameLook.draw(c, r, f, seen, if (leaving > 0f) 0f else 1f, on == On.FRAMES && n == lit && (landingId < 0 || age > 187) && SystemClock.uptimeMillis() >= goingAt)
        }
        if (long) { leavingFrame(c); c.drawRect(0f, H - 108f, W, H, fade); c.drawRect(0f, 0f, W, 49f, fadeTop); c.restore() }
    }
    private val moved get() = SystemClock.uptimeMillis() - landedAt > 139

    private fun dock(c: Canvas) {
        // After a landing the page marks come last.
        val marks = if (landingId < 0) 1f else ((SystemClock.uptimeMillis() - landedAt - 250) / 200f).coerceIn(0f, 1f)
        if (foot.draw(c, lastPane + 2, pane.roundToInt() + 1, HomeActivity.hub?.unread == true, marks, on == On.DOCK && SystemClock.uptimeMillis() >= goingAt)) postInvalidateOnAnimation()
    }

    // ---- touch: pages follow the finger, then settle in 250 ms

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var from = 0f; private var dragging = false; private var slipping = false; private var lastY = 0f
    private var settle: ValueAnimator? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.rawX; val y = e.rawY
        val raw = MotionEvent.obtain(e).apply { offsetLocation(x - e.x, y - e.y) }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(raw); raw.recycle()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { on = On.NONE; x0 = x; y0 = y; dragging = settle?.isRunning == true; settle?.cancel(); from = pane }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && !slipping && abs(x - x0) > SLOP && abs(x - x0) > abs(y - y0)) { dragging = true; x0 = x }
                if (!dragging && !slipping && pane == 0f && frames.isNotEmpty() && abs(y - y0) > SLOP) { slipping = true; slip.grab(); lastY = y }
                if (slipping) { slip.drag(y - lastY); lastY = y; invalidate() }
                if (dragging) { pane = (from - (x - x0) / W).coerceIn(-1f, lastPane.toFloat()); place() }
            }
            MotionEvent.ACTION_UP -> if (slipping) {
                slipping = false; speed.computeCurrentVelocity(1000); slip.release(-speed.yVelocity, System.nanoTime()); invalidate()
            } else if (dragging) {
                speed.computeCurrentVelocity(1000)
                val v = -speed.xVelocity / W
                val to = when { v > .6f -> kotlin.math.floor(pane) + 1; v < -.6f -> kotlin.math.ceil(pane) - 1; else -> pane.roundToInt().toFloat() }
                slide(to.coerceIn(-1f, lastPane.toFloat()))
            } else if (abs(y - y0) < SLOP) tap(x, y)
            MotionEvent.ACTION_CANCEL -> if (!held) { drop(); slide(pane.roundToInt().toFloat()) }
        }
        return true
    }

    private fun drop() { if (slipping) { slipping = false; slip.release(0f, System.nanoTime()); invalidate() } }

    /** Frames scrolled down are drawn back by a finger that begins on the status bar, too. */
    val drawnBack = object : Drawn {
        private var last = Float.NaN
        override fun pull(y: Float) { if (last.isNaN()) { settle?.cancel(); on = On.NONE; slip.grab() } else slip.drag(y - last); last = y; invalidate() }
        override fun letGo(speed: Float) { last = Float.NaN; slip.release(if (speed == -1f) 0f else -speed * 1000, System.nanoTime()); invalidate() }
    }
    val scrolled get() = pane == 0f && slip.at > 0f

    private fun slide(to: Float, ms: Long = 250) {
        settle?.cancel()
        settle = ValueAnimator.ofFloat(pane, to).apply {
            duration = ms; interpolator = PathInterpolator(.215f, .61f, .355f, 1f)
            addUpdateListener { pane = it.animatedValue as Float; place() }
            start()
        }
    }

    /** Milliseconds until home stands still. */
    fun sliding() = settle?.takeIf { it.isRunning }?.let { (it.duration - it.currentPlayTime).coerceAtLeast(0L).toFloat() } ?: 0f

    private fun tap(x: Float, y: Float) {
        if (y > 618f && x < 118f) { slide(-1f); return }
        if (y > 618f && x > 602f) { camera(); return }
        if (y > 618f) foot.mark(x, lastPane + 2).let { if (it >= 0) { slide(it - 1f); return } }
        when {
            pane < 0f -> return
            pane == 0f -> frames.indices.forEach { n ->
                val r = frameRect(n)
                if (r.contains(x, y)) { if (going != null) return; if (y > r.bottom - FrameLook.FOOT && x > r.right - 60f) close(n) else openFrame(n); return }
            }
            else -> {
                val col = ((x - 22f) / 135f).toInt(); val row = ((y - 45f) / 179f).toInt()
                if (col !in 0 until COLS || row !in 0 until PER_PAGE / COLS) return
                val a = apps.getOrNull((pane.roundToInt() - 1) * PER_PAGE + row * COLS + col) ?: return
                open(a)
            }
        }
    }

    private fun camera() { apps.firstOrNull { "camera" in it.info.name.lowercase() }?.let(::open) }

    private fun openFrame(n: Int) {
        val f = frames.getOrNull(n) ?: return
        AppLift.work.execute { tasks.open(f.taskId, null) }
    }

    /** Home goes to the frames, and the app grows out of its own. */
    private fun open(a: App) {
        // With a mailbox here its letters are in the Hub, one step away.
        if (a.info.componentName.className == dev.tenshell.mail.MailActivity::class.java.name && dev.tenshell.mail.Letters.of(context).boxes().isNotEmpty()) { HomeActivity.hub?.talk("mail", true); toHubNow(); return }
        val pkg = Own.id(a.info.componentName)
        var n = frames.indexOfFirst { it.packageName == pkg }
        if (n < 0) { frames = frames + Frame(-1, a.name, pkg, null, a.icon); n = frames.size - 1; slip.end = reach() }
        show(n)
        slide(0f, 165)
        context.getSystemService(LauncherApps::class.java).startMainActivity(a.info.componentName, a.info.user, null, ActivityOptions.makeBasic().setSplashScreenStyle(SplashScreen.SPLASH_SCREEN_STYLE_SOLID_COLOR).toBundle())
    }

    private companion object {
        val ARROWS = setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)
        val PRESS = setOf(KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER)
        const val W = 720f; const val H = 720f
        const val COLS = 5; const val PER_PAGE = 15; const val ICON = 90; const val SLOP = 12f
    }
}
