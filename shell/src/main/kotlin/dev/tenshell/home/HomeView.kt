package dev.tenshell.home

import dev.tenshell.system.Own

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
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
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.PathInterpolator
import android.window.SplashScreen
import dev.tenshell.kit.Act
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Held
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
 * The home screen: the Hub on the left, then the Active Frames, then the app grid pages. Panes -1, 0, 1...
 * The Hub does not move. The other panes slide over it together.
 */
class HomeView(context: Context) : View(context) {
    /** An app, or a folder of apps, which has no [info]. */
    private inner class App(val info: LauncherActivityInfo?, val icon: Bitmap?, val name: String, val key: String = info!!.componentName.flattenToShortString(), val inside: List<App> = emptyList()) {
        val folder get() = info == null
        fun with(apps: List<App> = inside, called: String = name) = App(null, null, called, key, apps)
        /** The label under the icon, on up to two lines. */
        val lines by lazy {
            val n = label.breakText(name, true, 130f, null); val cut = if (n >= name.length) -1 else name.lastIndexOf(' ', n)
            fun short(t: String) = TextUtils.ellipsize(t, label, 130f, TextUtils.TruncateAt.END)
            if (cut <= 0) listOf(short(name)) else listOf<CharSequence>(name.take(cut), short(name.drop(cut + 1)))
        }
    }

    private val tasks = Tasks(context)
    private var apps = listOf<App>()          // Home screen icons, including folders.
    private var all = listOf<App>()           // All installed apps.
    private var frames = listOf<Frame>()
    private var pane = 1f
    private var side = -1f              // How far home is shifted while an app is swiped up, or -1 if none is.
    private var landingId = -1
    private var landedAt = 0L

    private val pages get() = (here.size + PER_PAGE - 1) / PER_PAGE
    private val lastPane get() = maxOf(1, pages)

    private val label = Look.text(24f, Look.regular, Color.WHITE, Paint.Align.CENTER).apply { setShadowLayer(3f, 0f, 1f, 0xC0000000.toInt()) }
    private val strip = Look.text(28f, Look.regular, 0xFF262626.toInt())
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val wall = Paint().apply { shader = LinearGradient(0f, 0f, 0f, H, 0xFF14232E.toInt(), 0xFF05080B.toInt(), Shader.TileMode.CLAMP) }
    private val shade = Paint().apply { shader = LinearGradient(-16f, 0f, 0f, 0f, 0, 0x45000000, Shader.TileMode.CLAMP) }

    init { isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false }
    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e) { c, k -> (context as HomeActivity).onKeyDown(c, k) }

    // ---- Contents

    private val kept get() = context.getSharedPreferences("home", 0)

    fun loadApps() = AppLift.work.execute {
        val list = context.getSystemService(LauncherApps::class.java).getActivityList(null, Process.myUserHandle())
            .filter { !Own.hidden(context, it.componentName.packageName) }
            .map { App(it, bitmap(it), it.label.toString()) }
        val by = list.associateBy { it.key }
        val folders = Folders.parse(Own.moved(context, kept.getString("folders", null) ?: "")).map { k -> App(null, null, k.name, k.key, k.apps.mapNotNull(by::get)) }.filter { it.inside.isNotEmpty() }
        val away = folders.flatMap { f -> f.inside.map { it.key } }.toSet()
        val placed = Places.sorted(list.filter { it.key !in away } + folders, Own.moved(context, kept.getString("order", null) ?: "").lines(), { it.key }, { it.name })
        post { all = list; settle(placed); frames.forEach(::dressed); invalidate() }
    }

    private fun bitmap(info: LauncherActivityInfo): Bitmap {
        val calendar = Own.id(info.componentName).endsWith("/CalendarActivity")
        Look.appIcon(Own.picture(Own.id(info.componentName)))?.let { return if (calendar) today(it) else it }
        val b = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888)
        info.getIcon(320).apply { setBounds(0, 0, ICON, ICON) }.draw(Canvas(b))
        return if (calendar) today(b) else b.copy(Bitmap.Config.HARDWARE, false)
    }

    /** The Calendar icon is blank, so today's date is drawn on it. */
    private fun today(page: Bitmap): Bitmap {
        val b = Bitmap.createBitmap(156, 156, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawBitmap(page.copy(Bitmap.Config.ARGB_8888, false), null, Rect(0, 0, 156, 156), Paint(Paint.FILTER_BITMAP_FLAG))
        day = LocalDate.now()
        c.drawText("${day.dayOfMonth}", 78f, 126f, Look.text(84f, Look.regular, 0xFF262626.toInt(), Paint.Align.CENTER))
        c.drawText(day.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, resources.configuration.locales[0]).uppercase(), 78f, 35f, Look.text(24f, Look.semibold, Color.WHITE, Paint.Align.CENTER))
        return b.copy(Bitmap.Config.HARDWARE, false)
    }
    private var day: LocalDate = LocalDate.now()

    /** Frames keep their order: a new app goes last and a reopened one stays in place. */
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
    private fun dressed(f: Frame) { if (f.icon == null) f.icon = all.firstOrNull { Own.id(it.info!!.componentName) == Own.main(f.packageName) }?.icon }
    private var recent = listOf<Int>()
    private val slip = Scroll()

    fun picture(id: Int, shot: Bitmap?) { frames.firstOrNull { it.taskId == id }?.let { if (shot != null) it.picture = shot; invalidate() } }

    // ---- Swiping up from an app

    fun lifted(shift: Float, up: Float = 0f) { if (shift >= 0f) peek(up) else peekOut(); if (side != shift) { side = shift; place() } }

    /** Unread counts shown at the left during the swipe: an icon and a count for each app. */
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

    // ---- Swiping up on home: pages shrink toward a point above their middle and the dock hides

    private var small = 0f
    private var held = false
    private var dockOut = 0f
    private var dockMove: ValueAnimator? = null
    private var grow: ValueAnimator? = null
    private var liftFrom = 0f

    fun liftStart() { endEdit(); settle?.cancel(); grow?.cancel(); held = true; dragging = false; drop(); on = On.NONE; liftFrom = pane.roundToInt().toFloat(); if (!atHub) dock(1f, 200) }

    fun held(up: Float, right: Float) {
        if (folder != null) { small = up; place(); return }
        if (liftFrom < 0f) { pane = -1f + 122f / 720f * up; HomeActivity.hub?.shade(true) } else { small = up; if (right > 0f || side > 0f) side = if (right > 0f) right else -1f }
        if (up > 0f && held) peek(if (liftFrom < 0f) 1f else up)
        place()
    }

    private fun dock(to: Float, ms: Long, wait: Long = 0) {
        dockMove?.cancel()
        dockMove = ValueAnimator.ofFloat(dockOut, to).apply { duration = ms; startDelay = wait; addUpdateListener { dockOut = it.animatedValue as Float; invalidate() }; start() }
    }

    fun liftToHub() { small = 0f; side = -1f; dockMove?.cancel(); dockOut = 0f; held = false; peekOut(); showHub() }

    /** The finger is lifted: go to the Active Frames or return to full size. */
    fun liftEnd(goes: Boolean, slid: Boolean, dx: Float, end: () -> Unit) {
        if (liftFrom >= 0f) peekOut()
        if (folder != null) {
            val from = small; val shuts = goes || slid
            if (shuts) shut()
            dock(0f, 170, if (shuts) 130 else 60)
            run(if (shuts) 150 else maxOf(120f, 336f * Math.pow(small.toDouble(), .3).toFloat()).toLong(), { t -> small = from * (1 - if (shuts) t * t else Swipe.inOut(t)); place() }, 0) { held = false; small = 0f; place(); end() }
            return
        }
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

    /** Returns where an app's frame is, for its closing animation. [lit] selects it, for key use. */
    fun landing(id: Int, pkg: String = "", lit: Boolean = false): RectF {
        closeNow(); settle?.cancel(); pane = 0f; leaving = -1f
        landingId = id; landedAt = SystemClock.uptimeMillis()
        val n = place(id, pkg)
        show(n)
        on = if (lit) On.FRAMES else On.NONE; this.lit = n
        place()
        return frameRect(n)
    }

    /** The frame index of an app, adding a new frame at the end if needed. */
    private fun place(id: Int, pkg: String): Int {
        val n = frames.indexOfFirst { it.taskId == id }.let { if (it >= 0) it else frames.indexOfFirst { f -> pkg != "" && f.packageName == pkg } }
        if (n >= 0) return n
        frames = frames + Frame(id, all.firstOrNull { Own.id(it.info!!.componentName) == Own.main(pkg) }?.name ?: "", pkg, null).also(::dressed)
        slip.end = reach()
        loadFrames()
        return frames.size - 1
    }

    fun frame(id: Int) = frames.firstOrNull { it.taskId == id }
    fun frame(pkg: String) = frames.firstOrNull { it.packageName == pkg }
    fun frameOf(id: Int, pkg: String): RectF { val n = place(id, pkg); show(n); return frameRect(n) }

    /** Updates the app's frame with Android's last picture of it. */
    fun refresh(id: Int, then: () -> Unit) = AppLift.work.execute {
        val b = tasks.picture(id)
        post { if (b != null) frame(id)?.picture = b; invalidate(); post(then) }
    }

    /** Ends any animation so everything is drawn in place. */
    fun rest() { leaving = -1f; HomeActivity.hub?.dim(0f); invalidate() }

    private fun show(n: Int) {
        val y = n / 2 * 273f
        if (y < slip.at) slip.to(y) else if (y > slip.at + 273f) slip.to(y - 273f)
    }

    /** The next app to be left should go to the Hub. */
    var hubNext
        get() = SystemClock.uptimeMillis() - hubAsked < 1000
        set(yes) { hubAsked = if (yes) SystemClock.uptimeMillis() else -5000 }
    private var hubAsked = -5000L
    /** Goes to the Hub from home, from an app being closed or from one just closed. */
    fun hubFrom(front: Boolean) { if (front || SystemClock.uptimeMillis() - landedAt < 600) { hubNext = false; if (!atHub) toHubNow() } else { hubNext = true; postDelayed({ if (hubAsked >= 0) { hubNext = false; if (!atHub) toHubNow() } }, 500) } }
    fun toHubNow() { endEdit(); closeNow(); slide(-1f) }
    fun showHub() { endEdit(); closeNow(); pane = -1f; place() }

    /** Dragging the Hub left brings home back in from the right. */
    fun pull(dx: Float) { settle?.cancel(); pane = (-1f - dx / W).coerceIn(-1f, 0f); place() }
    fun letGo(speed: Float) = slide(if (speed < -300 || (speed < 300 && pane > -.5f)) 0f else -1f)

    /** Called when the Hub opens or closes, so key input goes to the front screen. */
    var toHub: (Boolean) -> Unit = {}
    private var there = false
    private fun place() { if (atHub != there) { there = atHub; toHub(there); if (there) dev.tenshell.system.ShellService.preview?.aside() }; if (side > 0f) HomeActivity.hub?.shade(true) else if (!held) HomeActivity.hub?.shade(false); translationX = when { side > 0f -> side; pane < 0f && side < 0f -> -pane * W; else -> 0f }; invalidate() }

    private var leaving = -1f
    /** [ms] into an app opening from its frame, the other frames shrink to the middle and the dock sinks. */
    fun leaving(ms: Float) { if (leaving != ms) { leaving = ms; invalidate() } }

    val atHub get() = pane < -.5f
    /** End key on home: from the Hub or an app page, go to Active Frames and select one. */
    fun goHome() { if (editing) { endEdit(); return }; if (folder != null) { shut(); return }; if (pane != 0f) { light(); slide(0f) } }

    /** Back goes to the previous page. On Active Frames it closes the selected app. */
    fun back() {
        when {
            inHand -> { inHand = false; invalidate() }
            editing -> endEdit()
            folder != null -> shut()
            on == On.DOCK && foot.entered -> { foot.entered = false; invalidate() }
            pane < 0f -> { light(); slide(0f) }
            pane.roundToInt() > 1 -> slide(pane.roundToInt() - 1f)
            pane > 0f -> { light(); slide(0f) }
            on == On.FRAMES && lit in frames.indices -> close(lit)
        }
    }

    /** The frames scroll until the last row is clear of the dock. */
    private fun reach() = maxOf(0f, (frames.size + 1) / 2 * FrameLook.PITCH - 581f)

    // A closed frame shrinks to its top edge, then later frames move up, as on BlackBerry 10.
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

    /** Shown when no apps are open. */
    private val today = Look.text(86f, Look.regular, 0x59FFFFFF, Paint.Align.CENTER)

    // ---- Editing icons, like BlackBerry 10 except for the "i" button

    var editing = false; private set
    private var editAt = 0L; private var touchedAt = 0L
    private val calm = Glide { invalidate() }            // Finishes the pulse animation after editing ends.
    private var chosen: App? = null                      // The last held icon, which shows the "i" button.
    private var inHand = false                           // True if the trackpad holds the icon, so arrows move it.
    private var carried: App? = null
    private var cx = 0f; private var cy = 0f; private var gripX = 0f; private var gripY = 0f; private var fingerX = 0f
    private var took = false                             // True once the dragged icon has moved from its place.
    private var gap: Places.Gap? = null
    private val grown = Glide { invalidate() }
    private var stood = mapOf<String, FloatArray>(); private var movedAt = 0L; private var put: App? = null
    /** Shows a dialog when an app cannot be deleted. [menu] opens the BlackBerry key menu. */
    var ask: (String, String, Array<Act>) -> Unit = { _, _, _ -> }
    var menu: (Held) -> Unit = {}

    private val page get() = (if (settle?.isRunning == true) aim else pane).roundToInt()
    private fun drawnIn() = if (editing) Places.pulse(SystemClock.uptimeMillis() - editAt) else calm.at

    private fun edit() {
        touchedAt = SystemClock.uptimeMillis()
        if (editing) return
        editing = true; editAt = touchedAt; calm.set(0f); foot.entered = false; invalidate()
    }
    fun endEdit() {
        if (!editing) return
        letDown(false); val from = drawnIn(); editing = false; inHand = false; chosen = null
        calm.set(from); calm.go(0f, 200f, ease = Swipe::inOut); invalidate()
    }

    /** Animates each icon from its old position to its new one. */
    private fun settle(list: List<App>) {
        val old = here.withIndex().associate { (i, a) -> a.key to spot(a, i) }; val were = here.map { it.key }; val first = apps.isEmpty()
        apps = list
        if (fold != null && folder == null) closeNow()
        val now = here
        chosen = now.firstOrNull { it.key == chosen?.key }; put = now.firstOrNull { it.key == put?.key }
        if (carried != null) { carried = now.firstOrNull { it.key == carried?.key }; if (carried == null) letDown(false) }
        if (were != now.map { it.key } && !first) { stood = old; movedAt = SystemClock.uptimeMillis() }
        if (pane > lastPane && settle?.isRunning != true) slide(lastPane.toFloat())
        if (on == On.APPS && page > 0) { val n = now.size - (page - 1) * PER_PAGE; if (lit >= n) lit = maxOf(0, n - 1) }
    }
    /** Sets the home screen icons and saves them. */
    private fun keep(list: List<App>) {
        settle(list)
        kept.edit().putString("order", apps.joinToString("\n") { it.key }).putString("folders", Folders.text(apps.filter { it.folder }.map { f -> Folders.Kept(f.key, f.name, f.inside.map { it.key }) })).apply()
    }
    private fun spot(a: App, n: Int): FloatArray {
        val x = Places.x(n); val y = Places.y(n); val from = stood[a.key] ?: return floatArrayOf(x, y)
        val t = (SystemClock.uptimeMillis() - movedAt) / 330f
        if (t >= 1f) return floatArrayOf(x, y)
        val k = Swipe.inOut(t.coerceAtLeast(0f)); return floatArrayOf(from[0] + (x - from[0]) * k, from[1] + (y - from[1]) * k)
    }
    private fun move(from: Int, to: Int) {
        if (from == to || from !in here.indices || to !in here.indices) return
        val list = Places.moved(here, from, to); val f = folder
        keep(if (f == null) list else apps.map { if (it === f) f.with(list) else it })
    }

    private val hold = Runnable { appAt(x0, y0)?.let { performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); edit(); take(it) } }
    private fun appAt(x: Float, y: Float): App? {
        if (page < 1) return null
        val col = ((x - 22f) / 135f).toInt(); val row = ((y - 45f) / 179f).toInt()
        return if (x < 22f || y < 45f || col >= COLS || row >= PER_PAGE / COLS) null else here.getOrNull((page - 1) * PER_PAGE + row * COLS + col)
    }
    private fun take(a: App) {
        val n = here.indexOf(a); if (n < 0) return
        carried = a; chosen = a; inHand = false; took = false; gap = null; put = null
        cx = Places.x(n) - (page - 1) * W; cy = Places.y(n); gripX = cx - x0; gripY = cy - y0; fingerX = x0
        grown.set(0f); grown.go(1f, 200f, ease = Swipe::inOut); invalidate()
    }
    private fun carry(x: Float, y: Float) {
        fingerX = x; cx = x + gripX; cy = y + gripY; touchedAt = SystemClock.uptimeMillis()
        if (!took && (abs(x - x0) > SLOP || abs(y - y0) > SLOP)) took = true
        aimGap()
        val out = folder != null && cy + ICON / 2 > H - STRIP
        if (out != overStrip) { overStrip = out; removeCallbacks(takeOut); if (out) postDelayed(takeOut, 1000) }
        val on = under(); val far = abs(cx - stillX) > SLOP || abs(cy - stillY) > SLOP
        if (on !== joinOn || far && !joined) { stillX = cx; stillY = cy; part(); joinOn = on; removeCallbacks(join); if (on != null) postDelayed(join, 400) }
        val edge = x < 40f || x > W - 40f
        if (edge != turning) { turning = edge; removeCallbacks(turn); if (edge) postDelayed(turn, 700) }
        invalidate()
    }
    private fun aimGap() { gap = if (took && !joined && !overStrip) Places.gap(cx, cy, (here.size - (page - 1) * PER_PAGE).coerceIn(0, PER_PAGE)) else null }

    // An icon held still over another joins it in a folder.
    private var joinOn: App? = null; private var joined = false; private var stillX = 0f; private var stillY = 0f
    private val near = Glide { invalidate() }
    private fun under(): App? {
        val a = carried ?: return null
        if (folder != null || a.folder || !took) return null
        for (n in (page - 1) * PER_PAGE until minOf(apps.size, page * PER_PAGE)) if (n >= 0 && apps[n] !== a && abs(Places.x(n) - (page - 1) * W - cx) < 38f && abs(Places.y(n) - cy) < 42f) return apps[n]
        return null
    }
    private fun part() { removeCallbacks(join); if (joined) { joined = false; near.go(0f, 150f, ease = Swipe::inOut) } }
    private val join = Runnable {
        val on = joinOn; val a = carried
        if (on == null || a == null) return@Runnable
        if (!on.folder) { joined = true; gap = null; near.go(1f, 150f, ease = Swipe::inOut); invalidate(); return@Runnable }
        joinOn = null; gap = null; keepIn(a, on); apps.firstOrNull { it.key == on.key }?.let(::openFolder)
    }
    /** Moves a home screen app to the end of a folder. */
    private fun keepIn(a: App, f: App) { val hand = carried; carried = null; keep(apps.filter { it !== a }.map { if (it === f) f.with(f.inside + a) else it }); carried = hand }
    private fun make(a: App, on: App?) {
        val before = apps; val n = Folders.number(apps.map { it.key }); val f = App(null, null, "Folder $n", Folders.PREFIX + n, listOfNotNull(on, a))
        keep(if (on == null) apps.map { if (it === a) f else it } else apps.filter { it !== a }.map { if (it === on) f else it }); endEdit()
        name("Create", "Create", f.name) { t -> if (t == null) keep(before) else rename(f.key, t) }
    }
    private fun rename(key: String, to: String) = keep(apps.map { if (it.key == key) it.with(called = to) else it })
    private fun askName(f: App) { endEdit(); name("Rename \"${f.name}\"", "Rename", f.name) { if (it != null) rename(f.key, it) } }
    /** Asks for a folder name, given a title, a button label and the current name. */
    var name: (String, String, String, (String?) -> Unit) -> Unit = { _, _, _, _ -> }

    // ---- Open folder: home fades, the wallpaper darkens and the folder's icons fly out

    private var fold: String? = null
    private val folder get() = fold?.let { k -> apps.firstOrNull { it.key == k } }
    /** The visible icons: home's or the open folder's. Folder pages are panes 1, 2 and so on. */
    private val here get() = folder?.inside ?: apps
    private var homePane = 1f; private var foldAt = 0L; private var foldX = 0f; private var foldY = 0f
    private var was: App? = null; private var wasPane = 1f; private var shutAt = 0L; private var launched = false
    private fun part(ms: Long, from: Int, long: Int) = ((ms - from) / long.toFloat()).coerceIn(0f, 1f)
    private fun placeOf(f: App) { val n = apps.indexOf(f); if (n >= 0) { foldX = Places.x(n) % W; foldY = Places.y(n); homePane = n / PER_PAGE + 1f } }

    private fun openFolder(f: App) {
        settle?.cancel(); if (carried == null) endEdit()
        homePane = pane.roundToInt().toFloat(); placeOf(f); fold = f.key; was = null; foldAt = SystemClock.uptimeMillis(); stood = emptyMap(); put = null
        val hand = carried; pane = if (hand == null) 1f else lastPane.toFloat(); if (on != On.NONE) { on = On.APPS; lit = 0 }
        // An icon being dragged into the folder is added to it at once.
        if (hand != null) { carried = here.firstOrNull { it.key == hand.key }; chosen = carried; aimGap() }
        invalidate()
    }
    private fun shut() {
        val f = folder ?: return
        val back = carried == null && !editing; if (carried == null) endEdit()
        settle?.cancel(); placeOf(f); was = f; wasPane = pane; shutAt = SystemClock.uptimeMillis(); launched = false; fold = null; pane = homePane; stood = emptyMap(); put = null
        if (on == On.APPS && back) lit = apps.indexOf(f) % PER_PAGE
        invalidate()
    }
    private fun closeNow() { if (fold == null) return; settle?.cancel(); fold = null; was = null; pane = homePane; stood = emptyMap(); put = null; overStrip = false; removeCallbacks(takeOut); invalidate() }

    /** Holding an icon over the bottom strip for a second takes it out of the folder. */
    private var overStrip = false
    private val stripUp = Glide { invalidate() }
    private val takeOut = Runnable { val a = carried; if (a != null && overStrip) { overStrip = false; out(a); chosen = carried; stillX = cx; stillY = cy; aimGap() } }
    private fun out(a: App) {
        val f = folder ?: return; val at = apps.indexOf(f); val hand = carried
        carried = null; val edits = editing; editing = false; shut(); editing = edits; carried = hand
        val left = Folders.left(apps, at, f.inside.filter { it !== a }) { f.with(it) }
        keep(left.toMutableList().apply { add(minOf(at + if (f.inside.size > 1) 1 else 0, size), a) })
    }

    /** Opacity of the home grid and dock while a folder is open or closing. */
    private fun homeSeen(now: Long) = if (folder != null) 1 - part(now - foldAt, 0, 130) else if (was != null && !launched) part(now - shutAt, 150, 150) else 1f
    private fun dim(now: Long) = .55f * if (folder != null) part(now - foldAt, 195, 110) else if (was != null) 1 - part(now - shutAt, 0, 130) else 0f
    private fun folded(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val f = folder; val seen = homeSeen(now)
        if (seen > 0f) {
            c.saveLayerAlpha(0f, 0f, W, H, (seen * 255).roundToInt())
            if (launched) frames(c) else grid(c, apps, homePane.roundToInt() - 1, false); c.restore()
        }
        c.save(); c.translate(0f, 3f)
        val a = f ?: was
        if (a != null) {
            val back = part(now - shutAt, 0, 150)
            val fly = if (f != null) Swipe.inOut(part(now - foldAt, 175, 150)) else if (launched) 1f else 1 - back * back
            val p = if (f != null) pane else wasPane
            if (launched && f == null) c.saveLayerAlpha(0f, 0f, W, H, ((1 - back) * 255).roundToInt()) else c.save()
            if (fly > 0f) for (i in 0..(a.inside.size - 1) / PER_PAGE) if (abs(i + 1 - p) < 1f) { c.save(); c.translate((i + 1 - p) * W, 0f); grid(c, a.inside, i, f != null && pane.roundToInt() == i + 1, fly); c.restore() }
            c.restore()
        }
        c.restore()
        if (now - foldAt < 460 || was != null) postInvalidateOnAnimation()
        if (f == null && now - shutAt > 310) was = null
    }
    private val title = Look.text(38f, Look.regular, Color.WHITE, Paint.Align.RIGHT); private val number = Look.text(20f, Look.semibold, 0xFF191919.toInt(), Paint.Align.CENTER)
    private val advice = Look.text(32f, Look.regular, Color.WHITE, Paint.Align.CENTER)
    private fun folderFoot(c: Canvas) {
        val now = SystemClock.uptimeMillis(); val f = folder; val a = f ?: was ?: return; val t = now - foldAt
        val seen = if (f != null) 1f else 1 - part(now - shutAt, 0, 100)
        val count = (a.inside.size + PER_PAGE - 1) / PER_PAGE; val at = (if (f != null) pane else wasPane).roundToInt() - 1
        c.save(); c.translate(0f, 108f * dockOut)
        if (t >= 335) for (i in 0 until count) {
            fill.color = Look.fade(0xFFE6E6E6.toInt(), seen); c.drawCircle(36f + 60f * i, 664f, if (i == at) 12f else 6f, fill)
            if (i == at) { number.alpha = (255 * seen).toInt(); c.drawText("${i + 1}", 36f + 60f * i, 671f, number) }
        }
        title.alpha = (255 * seen * part(t, 345, 100).let { it * it }).toInt(); val words = TextUtils.ellipsize(a.name, title, W - 40f - 60f * count, TextUtils.TruncateAt.END); c.drawText(words, 0, words.length, W - 14f, 679f, title)
        c.restore()
        val want = if (f != null && carried != null) 1f else 0f
        if (stripUp.to != want) stripUp.go(want, 170f, ease = if (want == 1f) Swipe::outQuad else { k -> k * k })
        if (stripUp.at > 0f) {
            val y = H - STRIP * stripUp.at
            strips.shader = if (overStrip) LIT else UNLIT
            c.save(); c.translate(0f, y); c.drawRect(0f, 0f, W, STRIP, strips)
            if (!overStrip) { fill.color = 0xFF28B5E4.toInt(); c.drawRect(0f, 0f, W, 4f, fill) }
            c.drawText("Drag an app icon here to move", W / 2, 47f, advice); c.drawText("it out of the folder.", W / 2, 86f, advice); c.restore()
        }
    }
    private val strips = Paint()
    private val LIT = LinearGradient(0f, 0f, 0f, STRIP, intArrayOf(0xFF0B7CA2.toInt(), 0xFF0EA9DD.toInt(), 0xFF0092C2.toInt()), floatArrayOf(0f, .18f, 1f), Shader.TileMode.CLAMP)
    private val UNLIT = LinearGradient(0f, 0f, 0f, STRIP, intArrayOf(0xFF1684A9.toInt(), 0xFF1482A6.toInt(), 0xFF0C7597.toInt()), floatArrayOf(0f, .18f, 1f), Shader.TileMode.CLAMP)

    /** Holding a dragged icon at an edge turns the page. */
    private var turning = false
    private val turn = object : Runnable {
        override fun run() {
            if (carried == null || !turning) return
            val to = page + if (fingerX < W / 2) -1 else 1
            if (to in 1..lastPane) { slide(to.toFloat()); aimGap() }
            postDelayed(this, 700)
        }
    }
    private var sunk: App? = null; private var sunkAt = 0L; private var sunkTo = floatArrayOf(0f, 0f)
    private fun letDown(there: Boolean) {
        val a = carried ?: return; val g = gap; val from = here.indexOf(a); val left = (page - 1) * W; val on = joinOn.takeIf { joined && there }
        carried = null; gap = null; turning = false; overStrip = false; removeCallbacks(turn); removeCallbacks(takeOut); removeCallbacks(join); joinOn = null; joined = false; touchedAt = SystemClock.uptimeMillis()
        if (on != null && from >= 0) {
            val n = apps.indexOf(on); sunk = a; sunkAt = touchedAt; sunkTo = floatArrayOf(Places.x(n) - left, Places.y(n)); near.set(0f); make(a, on); return
        }
        near.go(0f, 150f, ease = Swipe::inOut)
        if (from < 0) return
        if (there && g != null) move(from, Places.to(from, page - 1, g.before, here.size))
        // The dropped icon animates from the finger into its place.
        if (movedAt < SystemClock.uptimeMillis() - 20) { stood = emptyMap(); movedAt = SystemClock.uptimeMillis() }
        stood = stood + (a.key to floatArrayOf(left + cx, cy)); put = here.firstOrNull { it.key == a.key }
        grown.go(0f, 330f, ease = Swipe::inOut); invalidate()
    }

    private fun goes(a: App) = a.info != null && a.info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0 && a.info.componentName.packageName != context.packageName
    private fun about(a: App) { endEdit(); if (a.info != null) context.getSystemService(LauncherApps::class.java).startAppDetailsActivity(a.info.componentName, a.info.user, null, null) }
    private fun delete(a: App) {
        if (!goes(a)) return
        endEdit(); Gone.delete(context, a.info!!.componentName.packageName) { ask("\"${a.name}\" can't be deleted", "", arrayOf(Act("OK") {})) }
    }

    private fun editTap(x: Float, y: Float) {
        touchedAt = SystemClock.uptimeMillis()
        val f = folder
        if (f != null && y > 618f) { if (x > W - 30f - title.measureText(f.name)) askName(f) else if (x < 6f + 60f * lastPane) slide((x / 60f).toInt().coerceIn(0, lastPane - 1) + 1f) else endEdit(); return }
        if (y > 618f && x > 118f && x < 602f) foot.mark(x, lastPane).let { if (it >= 0) { slide(it + 1f); return } }
        val s = 1 - .2f * drawnIn()
        for (n in (page - 1) * PER_PAGE until minOf(here.size, page * PER_PAGE)) {
            val a = here[n]; val ax = Places.x(n) - (page - 1) * W; val top = Places.y(n) + MID - 84f * s
            fun hit(bx: Float) = abs(x - bx) < 30f && abs(y - top) < 30f
            if (goes(a) && hit(ax + 42f * s)) { delete(a); return }
            if (a === chosen && !a.folder && hit(ax - 42f * s)) { about(a); return }
        }
        endEdit()
    }

    private fun editKey(code: Int): Boolean {
        touchedAt = SystemClock.uptimeMillis()
        if (carried != null) return true
        val p = page
        if (on != On.APPS) { on = On.APPS; lit = here.indexOf(chosen).let { if (it / PER_PAGE == p - 1 && it >= 0) it % PER_PAGE else 0 }; chosen = here.getOrNull((p - 1) * PER_PAGE + lit); invalidate(); return true }
        val n = (p - 1) * PER_PAGE + lit; val a = here.getOrNull(n) ?: return true
        val to = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (inHand || lit % COLS > 0) n - 1 else if (p > 1) n - PER_PAGE + COLS - 1 else n
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (inHand || lit % COLS < COLS - 1) n + 1 else if (p < lastPane) minOf(n + PER_PAGE - COLS + 1, here.size - 1) else n
            KeyEvent.KEYCODE_DPAD_UP -> if (inHand || lit >= COLS) n - COLS else n
            KeyEvent.KEYCODE_DPAD_DOWN -> if (inHand || lit < PER_PAGE - COLS) (n + COLS).let { if (it >= here.size && n / COLS < (here.size - 1) / COLS) here.size - 1 else it } else n
            KeyEvent.KEYCODE_DEL -> { delete(a); return true }
            KeyEvent.KEYCODE_MENU -> {
                val f = folder
                menu(Held(a.name, "", buildList {
                    if (a.folder) add(Act("Open", "folder-open") { endEdit(); on = On.APPS; openFolder(a) })
                    add(Act("Move", "rearrange") { edit(); chosen = a; inHand = true; invalidate() })
                    if (a.folder) add(Act("Rename", "pencil-simple") { askName(a) })
                    else if (f != null) add(Act("Move Out of Folder", "folder") { endEdit(); out(a) })
                    else { for (g in apps.filter { it.folder }) add(Act("Move to ${g.name}", "folder") { endEdit(); keepIn(a, g) }); add(Act("New Folder", "folder") { make(a, null) }) }
                    if (!a.folder) add(Act("App Info", "info") { about(a) })
                    if (goes(a)) add(Act("Delete", "trash", "Del", last = true) { delete(a) })
                }))
                return true
            }
            in PRESS -> { inHand = !inHand; chosen = a; invalidate(); return true }
            else -> return false
        }
        if (to !in here.indices) return true
        if (inHand) move(n, to)
        if (to / PER_PAGE != p - 1) slide(to / PER_PAGE + 1f, 180)
        lit = to % PER_PAGE; chosen = here[to]; invalidate(); return true
    }

    /** Holding the trackpad down on an icon picks it up. A short press opens it. */
    private var pressing = false
    private val keyHold = Runnable { if (pressing) { pressing = false; val a = here.getOrNull((page - 1) * PER_PAGE + lit) ?: return@Runnable; performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); edit(); chosen = a; inHand = true; invalidate() } }
    fun keyUp(code: Int): Boolean {
        if (code !in PRESS || !pressing) return false
        pressing = false; removeCallbacks(keyHold)
        if (on == On.APPS && page > 0) here.getOrNull((page - 1) * PER_PAGE + lit)?.let(::open)
        return true
    }

    private fun icon(c: Canvas, a: App, x: Float, y: Float, s: Float, seen: Float = 1f) {
        c.save(); if (s != 1f) c.scale(s, s, x, y + MID)
        image.alpha = (255 * seen).toInt(); label.alpha = image.alpha
        if (a.icon != null) { box.set(x - ICON / 2f, y - ICON / 2f, x + ICON / 2f, y + ICON / 2f); c.drawBitmap(a.icon, null, box, image) }
        // A folder shows small icons of its first four apps, with no background.
        else for ((k, i) in a.inside.take(4).withIndex()) { val l = x - 41f + 45f * (k % 2); val t = y - 41f + 45f * (k / 2); box.set(l, t, l + 37f, t + 37f); i.icon?.let { c.drawBitmap(it, null, box, image) } }
        for ((k, t) in a.lines.withIndex()) c.drawText(t, 0, t.length, x, y + 79f + 26f * k, label)
        image.alpha = 255; label.alpha = 255; c.restore()
    }
    private fun badge(c: Canvas, name: String, x: Float, y: Float) {
        fill.style = Paint.Style.FILL; fill.color = 0x80000000.toInt(); c.drawCircle(x, y, 22f, fill)
        fill.style = Paint.Style.STROKE; fill.strokeWidth = 1.5f; fill.color = 0x40FFFFFF; c.drawCircle(x, y, 21f, fill); fill.style = Paint.Style.FILL
        Look.icon(c, name, x, y, 27f, 0xFFF0F0F0.toInt())
    }
    /** Draws the dragged icon on top, and the gap it would drop into. */
    private fun hand(c: Canvas) {
        sunk?.let { val t = (SystemClock.uptimeMillis() - sunkAt) / 270f; if (t < 1f) { val k = Swipe.inOut(t); icon(c, it, cx + (sunkTo[0] - cx) * k, cy + (sunkTo[1] - cy) * k, .55f * (1 - k)); postInvalidateOnAnimation() } else sunk = null }
        val a = carried ?: return
        gap?.let { fill.color = Look.ACCENT; c.drawRect(it.x - 2f, it.y, it.x + 2f, it.y + 173f, fill) }
        icon(c, a, cx, cy, (1 + .1f * grown.at) * (1 - .5f * near.at))
    }

    // ---- Trackpad highlight

    private enum class On { NONE, FRAMES, APPS, DOCK }
    private var on = On.NONE
    private var lit = 0

    private fun light() { if (frames.isEmpty()) { on = On.DOCK; foot.at = 1; foot.entered = false } else on = On.FRAMES; lit = 0; slip.to(0f) }

    fun key(code: Int, again: Boolean = false): Boolean {
        if (editing) return (again && code !in ARROWS) || editKey(code)
        if (again && code in PRESS) return true
        val page = pane.roundToInt()
        val count = if (page == 0) frames.size else (here.size - (page - 1) * PER_PAGE).coerceIn(0, PER_PAGE)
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
                page > (if (folder != null) 1 else 0) -> { slide(page - 1f, 180); if (page == 1) light() else lit += COLS - 1 }
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> when {
                on == On.DOCK -> if (foot.entered) slide(minOf(lastPane.toFloat(), page + 1f), 180) else foot.at = minOf(2, foot.at + 1)
                lit % cols < cols - 1 && lit + 1 < count -> lit++
                page < lastPane -> { slide(page + 1f, 180); on = On.APPS; lit = if (page == 0) 0 else lit / COLS * COLS; lit = lit.coerceAtMost((here.size - page * PER_PAGE - 1).coerceIn(0, PER_PAGE - 1)) }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> if (on != On.DOCK) { if (lit + cols < count) lit += cols else if (lit / cols < (count - 1) / cols) lit = count - 1 else if (folder == null) {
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
                On.APPS -> { pressing = true; removeCallbacks(keyHold); postDelayed(keyHold, 1000) }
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

    // ---- Drawing

    override fun onDraw(c: Canvas) {
        if (slip.step(dev.tenshell.system.Below.frame())) postInvalidateOnAnimation()
        val up = side >= 0f && landingId < 0 && !held
        if (translationX > 0f && translationX < W) c.drawRect(-16f, 0f, 0f, H, shade)
        val picture = Look.wallpaper
        if (picture != null) { box.set(0f, 0f, W, H); c.drawBitmap(picture, null, box, image) } else c.drawRect(0f, 0f, W, H, wall)
        if (!up) {
            dim(SystemClock.uptimeMillis()).let { if (it > 0f) c.drawColor(Color.argb((255 * it).toInt(), 0, 0, 0)) }
            c.save()
            val gone = (leaving.coerceAtLeast(0f) / 148f).let { it * it }.coerceAtMost(1f)
            if (gone < 1f) { if (small > 0f) c.scale(1 - .318f * small, 1 - .318f * small, 360f, 244.5f) else c.scale(1 - gone, 1 - gone, W / 2, H / 2); panes(c) }
            c.restore()
            val sunk = ((leaving - 50f) / 100f).coerceIn(0f, 1f); val rise = 1 - ((SystemClock.uptimeMillis() - landedAt - 50f) / 108f).coerceIn(0f, 1f)
            c.save(); c.translate(0f, 108f * maxOf(dockOut, sunk * sunk, if (landingId < 0) 0f else rise * rise)); if (folder == null && (was == null || launched)) dock(c) else homeFoot(c); c.restore(); folderFoot(c)
        }
        hand(c)
        column(c)
        if (editing) { if (carried == null && !inHand && SystemClock.uptimeMillis() - touchedAt > 10000) endEdit(); postInvalidateOnAnimation() }
        if (SystemClock.uptimeMillis() - movedAt < 360) postInvalidateOnAnimation() else if (stood.isNotEmpty()) { stood = emptyMap(); put = null }
        if (landedAt != 0L && SystemClock.uptimeMillis() - landedAt < 460) postInvalidateOnAnimation()
        else if (side < 0f) landingId = -1
    }

    private fun panes(c: Canvas) {
        if (folder != null || was != null) { folded(c); return }
        val p = pane.coerceAtLeast(0f)
        for (i in 0..lastPane) {
            val away = i - p
            if (abs(away) >= 1f) continue
            // Pages follow the finger. The Active Frames layer below moves at 0.7 of the speed.
            val under = i == 0
            val x = away * W * if (under) .7f else 1f
            val alpha = if (under) 1 - abs(away) else 1f
            if (alpha < 1f) c.saveLayerAlpha(0f, 0f, W, H, (alpha * 255).roundToInt()) else c.save()
            c.translate(x, 0f)
            if (under) frames(c) else grid(c, apps, i - 1, pane.roundToInt() == i)
            c.restore()
        }
    }

    /** [fly] is how far a folder's icons have moved out, from 0 to 1. */
    private fun grid(c: Canvas, list: List<App>, page: Int, now: Boolean, fly: Float = 1f) {
        val s = 1 - .2f * drawnIn(); var last = -1
        for (n in page * PER_PAGE until minOf(list.size, (page + 1) * PER_PAGE)) {
            val a = list[n]
            if (a.key == carried?.key) continue
            if (a === put) { last = n; continue }
            one(c, a, n, page, now, s, fly)
        }
        if (last >= 0) one(c, list[last], last, page, now, s, fly)
    }
    private fun one(c: Canvas, a: App, n: Int, page: Int, now: Boolean, pulse: Float, fly: Float) {
        val at = spot(a, n); val x = if (fly < 1f) foldX + (at[0] - page * W - foldX) * fly else at[0] - page * W; val y = if (fly < 1f) foldY + (at[1] - foldY) * fly else at[1]; val mine = inHand && a === chosen
        if (fly < 1f) { icon(c, a, x, y - MID * (1 - fly), fly, .5f + fly / 2); return }
        val s = if (mine) 1.1f else if (a === put) pulse + (1.1f - pulse) * grown.at else if (a === joinOn) pulse + (1.2f - pulse) * near.at else pulse
        if (now && on == On.APPS && n % PER_PAGE == lit) { box.set(x - 65f, y - 57f, x + 65f, y + 92f); highlight(c, box) }
        icon(c, a, x, y, s)
        if (!editing || mine) return
        val top = y + MID - 84f * s
        if (goes(a)) badge(c, "trash-fill", x + 42f * s, top)
        if (a === chosen && !a.folder) badge(c, "info-bold", x - 42f * s, top)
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

    /** The dock fades out and back while a folder opens or closes. */
    private fun homeFoot(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (folder != null) { val seen = homeSeen(now); if (seen <= 0f) return; val keep = pane; pane = homePane; val f = fold; fold = null; c.saveLayerAlpha(0f, 0f, W, H, (255 * seen).toInt()); dock(c); c.restore(); fold = f; pane = keep }
        else { val k = 1 - part(now - shutAt, 130, 170); if (k < 1f) { c.save(); c.translate(0f, 108f * k * k); dock(c); c.restore() } }
    }
    private fun dock(c: Canvas) {
        // After an app closes, the page dots appear last.
        val marks = if (landingId < 0) 1f else ((SystemClock.uptimeMillis() - landedAt - 250) / 200f).coerceIn(0f, 1f)
        if (foot.draw(c, lastPane + 2, pane.roundToInt() + 1, HomeActivity.hub?.unread == true, marks, on == On.DOCK && SystemClock.uptimeMillis() >= goingAt, editing)) postInvalidateOnAnimation()
    }

    // ---- Touch: pages follow the finger, then settle in 250 ms

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var from = 0f; private var dragging = false; private var slipping = false; private var lastY = 0f
    private var settle: ValueAnimator? = null; private var aim = 1f
    private val leftmost get() = if (editing || folder != null) 1f else -1f

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.rawX; val y = e.rawY
        val raw = MotionEvent.obtain(e).apply { offsetLocation(x - e.x, y - e.y) }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(raw); raw.recycle()
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) removeCallbacks(hold)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                on = On.NONE; inHand = false; x0 = x; y0 = y; dragging = settle?.isRunning == true; settle?.cancel(); from = pane; touchedAt = SystemClock.uptimeMillis()
                removeCallbacks(hold); if (!dragging && pane >= 1f && appAt(x, y) != null) postDelayed(hold, if (editing) 250 else 1000)
            }
            MotionEvent.ACTION_MOVE -> if (carried != null) carry(x, y) else {
                if (abs(x - x0) > SLOP || abs(y - y0) > SLOP) removeCallbacks(hold)
                if (!dragging && !slipping && abs(x - x0) > SLOP && abs(x - x0) > abs(y - y0)) { dragging = true; x0 = x }
                if (!dragging && !slipping && pane == 0f && frames.isNotEmpty() && abs(y - y0) > SLOP) { slipping = true; slip.grab(); lastY = y }
                if (slipping) { slip.drag(y - lastY); lastY = y; invalidate() }
                if (dragging) { pane = (from - (x - x0) / W).coerceIn(leftmost, lastPane.toFloat()); place() }
            }
            MotionEvent.ACTION_UP -> if (carried != null) letDown(true) else if (slipping) {
                slipping = false; speed.computeCurrentVelocity(1000); slip.release(-speed.yVelocity, System.nanoTime()); invalidate()
            } else if (dragging) {
                speed.computeCurrentVelocity(1000)
                val v = -speed.xVelocity / W
                val to = when { v > .6f -> kotlin.math.floor(pane) + 1; v < -.6f -> kotlin.math.ceil(pane) - 1; else -> pane.roundToInt().toFloat() }
                slide(to.coerceIn(leftmost, lastPane.toFloat()))
            } else if (abs(y - y0) < SLOP) { if (editing) editTap(x, y) else tap(x, y) }
            MotionEvent.ACTION_CANCEL -> if (carried != null) letDown(false) else if (!held) { drop(); slide(pane.roundToInt().toFloat()) }
        }
        return true
    }

    private fun drop() { if (slipping) { slipping = false; slip.release(0f, System.nanoTime()); invalidate() } }

    /** A drag starting on the status bar also scrolls the frames back. */
    val drawnBack = object : Drawn {
        private var last = Float.NaN
        override fun pull(y: Float) { if (last.isNaN()) { settle?.cancel(); on = On.NONE; slip.grab() } else slip.drag(y - last); last = y; invalidate() }
        override fun letGo(speed: Float) { last = Float.NaN; slip.release(if (speed == -1f) 0f else -speed * 1000, System.nanoTime()); invalidate() }
    }
    val scrolled get() = pane == 0f && slip.at > 0f

    private fun slide(to: Float, ms: Long = 250) {
        settle?.cancel(); aim = to
        settle = ValueAnimator.ofFloat(pane, to).apply {
            duration = ms; interpolator = PathInterpolator(.215f, .61f, .355f, 1f)
            addUpdateListener { pane = it.animatedValue as Float; place() }
            start()
        }
    }

    /** Milliseconds left in the slide animation. */
    fun sliding() = settle?.takeIf { it.isRunning }?.let { (it.duration - it.currentPlayTime).coerceAtLeast(0L).toFloat() } ?: 0f

    private fun tap(x: Float, y: Float) {
        if (folder != null) { if (y > 618f) { if (x < 6f + 60f * lastPane) slide((x / 60f).toInt().coerceIn(0, lastPane - 1) + 1f) } else appAt(x, y)?.let(::open); return }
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
                val a = appAt(x, y) ?: return
                open(a)
            }
        }
    }

    private fun camera() { all.firstOrNull { "camera" in it.info!!.name.lowercase() }?.let(::open) }

    private fun openFrame(n: Int) {
        val f = frames.getOrNull(n) ?: return
        AppLift.work.execute { tasks.open(f.taskId, null) }
    }

    /** Home moves to the Active Frames and the app opens out of its frame. */
    private fun open(a: App) {
        if (a.info == null) { openFolder(a); return }
        folder?.let { f -> settle?.cancel(); was = f; wasPane = pane; shutAt = SystemClock.uptimeMillis(); launched = true; fold = null; pane = 0f; homePane = 0f; stood = emptyMap() }
        // If a mailbox is set up, the mail app icon opens its mail in the Hub.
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
        const val COLS = Places.COLS; const val PER_PAGE = Places.PER_PAGE; const val MID = 41f; const val STRIP = 108f; const val ICON = 90; const val SLOP = 12f
    }
}
