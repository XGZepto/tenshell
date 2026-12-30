package dev.tenshell.home

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Process
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.PathInterpolator
import dev.tenshell.system.AppLift
import dev.tenshell.system.Opening
import dev.tenshell.ui.Look
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Home: the Hub at the left, the Active Frames, the pages of apps. Panes at -1, 0, 1...
 * The Hub never moves; the rest slides off it as one.
 */
class HomeView(context: Context) : View(context) {
    private class App(val info: LauncherActivityInfo, val icon: Bitmap, val name: String)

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
    private val number = Look.text(17f, Look.semibold, 0xFF202020.toInt(), Paint.Align.CENTER)
    private val strip = Look.text(28f, Look.regular, 0xFF262626.toInt())
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val wall = Paint().apply { shader = LinearGradient(0f, 0f, 0f, H, 0xFF14232E.toInt(), 0xFF05080B.toInt(), Shader.TileMode.CLAMP) }
    private val shade = Paint().apply { shader = LinearGradient(-16f, 0f, 0f, 0f, 0, 0x45000000, Shader.TileMode.CLAMP) }

    init { isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false }

    // ---- what is on it

    fun loadApps() = AppLift.work.execute {
        val list = context.getSystemService(LauncherApps::class.java).getActivityList(null, Process.myUserHandle())
            .filter { it.componentName.packageName != context.packageName }
            .map { App(it, bitmap(it), it.label.toString()) }.sortedBy { it.name.lowercase() }
        post { apps = list; invalidate() }
    }

    private fun bitmap(info: LauncherActivityInfo): Bitmap {
        Look.appIcon(info.componentName.packageName)?.let { return if (info.componentName.packageName == "org.lineageos.etar") today(it) else it }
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

    fun loadFrames() {
        if (day != LocalDate.now()) { day = LocalDate.now(); loadApps() }
        val known = frames
        AppLift.work.execute { val list = tasks.load(known); post { frames = list; invalidate() } }
    }

    fun picture(id: Int, shot: Bitmap?) { frames.firstOrNull { it.taskId == id }?.let { if (shot != null) it.picture = shot; invalidate() } }

    // ---- an app lifted off it

    fun lifted(shift: Float) { if (side != shift) { side = shift; place() } }

    fun landing(id: Int) {
        pane = 0f
        landingId = id; landedAt = SystemClock.uptimeMillis()
        val known = frames
        val mine = known.firstOrNull { it.taskId == id }
        if (mine != null) frames = listOf(mine) + (known - mine)
        else AppLift.work.execute { val list = tasks.load(known); post { frames = list; invalidate() } }
        invalidate()
    }

    fun firstFrame(): Rect = frameRect(0).let { Rect(it.left.roundToInt(), it.top.roundToInt(), it.right.roundToInt(), it.bottom.roundToInt()) }

    fun showHub() { pane = -1f; place() }

    /** The Hub's own drag, pulling home back in from the right. */
    fun pull(dx: Float) { settle?.cancel(); pane = (-1f - dx / W).coerceIn(-1f, 0f); place() }
    fun letGo(speed: Float) = slide(if (speed < -300 || (speed < 300 && pane > -.5f)) if (frames.isEmpty()) 1f else 0f else -1f)

    /** Home stands beside the Hub: it moves as one, and nothing on it is drawn again. */
    private fun place() { translationX = when { side > 0f -> side; pane < 0f && side < 0f -> -pane * W; else -> 0f }; invalidate() }

    private var leaving = 0f
    /** The frames beside an app that grows shrink away with the dock. */
    fun leaving(k: Float) { if (leaving != k) { leaving = k; invalidate() } }

    val atHub get() = pane < -.5f
    fun goHome() = slide(if (frames.isEmpty() || pane == 0f) 1f else 0f)
    fun back() { if (pane < 0f) slide(if (frames.isEmpty()) 1f else 0f) }

    // ---- drawing

    override fun onDraw(c: Canvas) {
        val up = side >= 0f && landingId < 0
        if (translationX > 0f && translationX < W) c.drawRect(-16f, 0f, 0f, H, shade)
        val picture = Look.wallpaper
        if (picture != null) { box.set(0f, 0f, W, H); c.drawBitmap(picture, null, box, image) } else c.drawRect(0f, 0f, W, H, wall)
        if (!up) {
            c.save()
            if (leaving > 0f) c.scale(1 - .3f * leaving, 1 - .3f * leaving, W / 2, H / 2)
            panes(c); c.restore()
            c.save(); c.translate(0f, 108f * leaving); dock(c); c.restore()
        }
        if (landedAt != 0L && SystemClock.uptimeMillis() - landedAt < 300) postInvalidateOnAnimation()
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
        for (n in 0 until PER_PAGE) {
            val a = apps.getOrNull(page * PER_PAGE + n) ?: return
            val x = 90f + 135f * (n % COLS); val y = 111f + 179f * (n / COLS)
            box.set(x - ICON / 2f, y - ICON / 2f, x + ICON / 2f, y + ICON / 2f); c.drawBitmap(a.icon, null, box, image)
            val t = TextUtils.ellipsize(a.name, label, 130f, TextUtils.TruncateAt.END)
            c.drawText(t, 0, t.length, x, y + ICON / 2f + 28f, label)
        }
    }

    private fun frameRect(n: Int): RectF {
        val x = 18f + (n % 2) * 351f; val y = 58f + (n / 2) * 273f
        return RectF(x, y, x + 333f, y + 255f)
    }

    private val src = Rect(); private val box = RectF()
    private fun frames(c: Canvas) {
        val age = SystemClock.uptimeMillis() - landedAt
        for ((n, f) in frames.withIndex()) {
            if (n >= 4) break
            val r = frameRect(n)
            val seen = if (landingId < 0) 1f else if (n == 0) ((age - 139) / 1f).coerceIn(0f, 1f) else ((age - 98) / 55f).coerceIn(0f, 1f)
            if (seen <= 0f) continue
            image.alpha = (seen * 255).roundToInt()
            val b = f.picture
            if (b != null && !b.isRecycled) {
                src.set(0, 0, b.width, (b.width * r.height() / r.width()).roundToInt().coerceAtMost(b.height))
                c.drawBitmap(b, src, r, image)
            } else { fill.color = 0xFF262626.toInt(); fill.alpha = image.alpha; c.drawRect(r, fill) }
            fill.color = Color.WHITE; fill.alpha = (seen * 242).roundToInt()
            c.drawRect(r.left, r.bottom - 44f, r.right, r.bottom, fill)
            strip.alpha = image.alpha
            val t = TextUtils.ellipsize(f.name, strip, 260f, TextUtils.TruncateAt.END)
            c.drawText(t, 0, t.length, r.left + 14f, r.bottom - 14f, strip)
            cross(c, r.right - 24f, r.bottom - 22f, image.alpha)
        }
        image.alpha = 255
    }

    private fun cross(c: Canvas, x: Float, y: Float, alpha: Int) {
        fill.color = 0xFF646464.toInt(); fill.alpha = alpha; fill.strokeWidth = 3f
        c.drawLine(x - 8, y - 8, x + 8, y + 8, fill); c.drawLine(x - 8, y + 8, x + 8, y - 8, fill)
    }

    private fun dock(c: Canvas) {
        Look.icon(c, "tray-fill", 42f, 666f, 60f, 0xFFE6E6E6.toInt())
        Look.icon(c, "camera-fill", 678f, 666f, 56f, 0xFFE6E6E6.toInt())
        if (HomeActivity.hub?.unread == true) { fill.color = 0xFFD9282D.toInt(); c.drawCircle(66f, 642f, 12f, fill); Look.icon(c, "star-fill", 66f, 642f, 16f, Color.WHITE) }
        val y = H - 54f; val n = lastPane + 2; val x0 = W / 2 - (n - 1) * 30f
        for (i in 0 until n) {
            val on = 1 - abs(pane - (i - 1)).coerceAtMost(1f)
            fill.color = 0xFFE6E6E6.toInt(); fill.alpha = (110 + 145 * on).roundToInt()
            val r = 6f + 6f * on
            if (i == 0) c.drawRect(x0 - r, y - r * .75f, x0 + r, y + r * .75f, fill) else c.drawCircle(x0 + i * 60f, y, r, fill)
            if (i > 1 && on > .5f) c.drawText("${i - 1}", x0 + i * 60f, y + 6f, number)
        }
    }

    // ---- touch: pages follow the finger, then settle in 250 ms

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var from = 0f; private var dragging = false
    private var settle: ValueAnimator? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.rawX; val y = e.rawY
        val raw = MotionEvent.obtain(e).apply { offsetLocation(x - e.x, y - e.y) }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(raw); raw.recycle()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = x; y0 = y; dragging = settle?.isRunning == true; settle?.cancel(); from = pane }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(x - x0) > SLOP && abs(x - x0) > abs(y - y0)) { dragging = true; x0 = x }
                if (dragging) { pane = (from - (x - x0) / W).coerceIn(-1f, lastPane.toFloat()); place() }
            }
            MotionEvent.ACTION_UP -> if (dragging) {
                speed.computeCurrentVelocity(1000)
                val v = -speed.xVelocity / W
                val to = when { v > .6f -> kotlin.math.floor(pane) + 1; v < -.6f -> kotlin.math.ceil(pane) - 1; else -> pane.roundToInt().toFloat() }
                slide(to.coerceIn(-1f, lastPane.toFloat()))
            } else if (abs(y - y0) < SLOP) tap(x, y)
            MotionEvent.ACTION_CANCEL -> slide(pane.roundToInt().toFloat())
        }
        return true
    }

    private fun slide(to: Float, ms: Long = 250) {
        settle?.cancel()
        settle = ValueAnimator.ofFloat(pane, to).apply {
            duration = ms; interpolator = PathInterpolator(.215f, .61f, .355f, 1f)
            addUpdateListener { pane = it.animatedValue as Float; place() }
            start()
        }
    }

    private fun tap(x: Float, y: Float) {
        if (y > 620f && x < 100f) { slide(-1f); return }
        if (y > 620f && x > 620f) { apps.firstOrNull { "camera" in it.info.name.lowercase() }?.let(::open); return }
        when {
            pane < 0f -> return
            pane == 0f -> frames.take(4).forEachIndexed { n, f ->
                val r = frameRect(n)
                if (r.contains(x, y)) {
                    if (y > r.bottom - 44f && x > r.right - 60f) { tasks.close(f.taskId); frames = frames - f; invalidate() }
                    else { val o = Opening.grow(r); AppLift.work.execute { tasks.open(f.taskId, o) } }
                    return
                }
            }
            else -> {
                val col = ((x - 22f) / 135f).toInt(); val row = ((y - 45f) / 179f).toInt()
                if (col !in 0 until COLS || row !in 0 until PER_PAGE / COLS) return
                val a = apps.getOrNull((pane.roundToInt() - 1) * PER_PAGE + row * COLS + col) ?: return
                open(a)
            }
        }
    }

    /** Home goes to the frames, and the app grows out of the first of them. */
    private fun open(a: App) {
        val pkg = a.info.componentName.packageName
        val mine = frames.firstOrNull { it.packageName == pkg } ?: Frame(-1, a.name, pkg, null)
        frames = listOf(mine) + (frames - mine)
        slide(0f, 165)
        context.getSystemService(LauncherApps::class.java).startMainActivity(a.info.componentName, a.info.user, null, Opening.grow(frameRect(0)))
    }

    private companion object {
        const val W = 720f; const val H = 720f
        const val COLS = 5; const val PER_PAGE = 15; const val ICON = 104; const val SLOP = 12f
    }
}
