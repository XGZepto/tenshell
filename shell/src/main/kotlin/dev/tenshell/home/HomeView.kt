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
import android.graphics.Typeface
import android.os.Process
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.PathInterpolator
import dev.tenshell.system.AppLift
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

    private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 22f; textAlign = Paint.Align.CENTER; setShadowLayer(3f, 0f, 1f, 0xC0000000.toInt()) }
    private val strip = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF262626.toInt(); textSize = 24f }
    private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 32f; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val image = Paint(Paint.FILTER_BITMAP_FLAG)
    private val wall = Paint().apply { shader = LinearGradient(0f, 0f, 0f, H, 0xFF14232E.toInt(), 0xFF05080B.toInt(), Shader.TileMode.CLAMP) }
    private val shade = Paint().apply { shader = LinearGradient(-16f, 0f, 0f, 0f, 0, 0x45000000, Shader.TileMode.CLAMP) }

    init { isFocusableInTouchMode = true }

    // ---- what is on it

    fun loadApps() = AppLift.work.execute {
        val list = context.getSystemService(LauncherApps::class.java).getActivityList(null, Process.myUserHandle())
            .filter { it.componentName.packageName != context.packageName }
            .map { App(it, bitmap(it), it.label.toString()) }.sortedBy { it.name.lowercase() }
        post { apps = list; invalidate() }
    }

    private fun bitmap(info: LauncherActivityInfo): Bitmap {
        val b = Bitmap.createBitmap(ICON, ICON, Bitmap.Config.ARGB_8888)
        info.getIcon(320).apply { setBounds(0, 0, ICON, ICON) }.draw(Canvas(b))
        return b.copy(Bitmap.Config.HARDWARE, false)
    }

    fun loadFrames() {
        val known = frames
        AppLift.work.execute { val list = tasks.load(known); post { frames = list; invalidate() } }
    }

    fun picture(id: Int, shot: Bitmap?) { frames.firstOrNull { it.taskId == id }?.let { if (shot != null) it.picture = shot; invalidate() } }

    // ---- an app lifted off it

    fun lifted(shift: Float) { if (side != shift) { side = shift; invalidate() } }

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

    fun showHub() { pane = -1f; invalidate() }

    fun goHome() = slide(if (frames.isEmpty() || pane == 0f) 1f else 0f)
    fun back() { if (pane < 0f) slide(if (frames.isEmpty()) 1f else 0f) }

    // ---- drawing

    override fun onDraw(c: Canvas) {
        val up = side >= 0f && landingId < 0
        val shift = when { side > 0f -> side; pane < 0f -> -pane * W; else -> 0f }
        if (shift > 0f) hub(c)
        c.save(); c.translate(shift, 0f)
        if (shift > 0f) c.drawRect(-16f, 0f, 0f, H, shade)
        c.drawRect(0f, 0f, W, H, wall)
        if (!up) { panes(c); dock(c) }
        c.restore()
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
            c.drawBitmap(a.icon, x - ICON / 2f, y - ICON / 2f, image)
            val t = TextUtils.ellipsize(a.name, label, 130f, TextUtils.TruncateAt.END)
            c.drawText(t, 0, t.length, x, y + ICON / 2f + 28f, label)
        }
    }

    private fun frameRect(n: Int): RectF {
        val x = 18f + (n % 2) * 351f; val y = 58f + (n / 2) * 273f
        return RectF(x, y, x + 333f, y + 255f)
    }

    private val src = Rect()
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
        val y = H - 54f; val n = lastPane + 2; val x0 = W / 2 - (n - 1) * 30f
        for (i in 0 until n) {
            val on = 1 - abs(pane - (i - 1)).coerceAtMost(1f)
            fill.color = 0xFFE6E6E6.toInt(); fill.alpha = (110 + 145 * on).roundToInt()
            val r = 6f + 6f * on
            if (i == 0) c.drawRect(x0 - r, y - r * .75f, x0 + r, y + r * .75f, fill) else c.drawCircle(x0 + i * 60f, y, r, fill)
            if (i > 1 && on > .5f) { label.color = 0xFF202020.toInt(); label.clearShadowLayer(); label.textSize = 16f; c.drawText("${i - 1}", x0 + i * 60f, y + 6f, label); label.color = Color.WHITE; label.textSize = 22f; label.setShadowLayer(3f, 0f, 1f, 0xC0000000.toInt()) }
        }
    }

    private fun hub(c: Canvas) {
        fill.color = 0xFF000000.toInt(); c.drawRect(0f, 0f, W, H, fill)
        fill.color = 0xFF262626.toInt(); c.drawRect(0f, 40f, W, 120f, fill)
        fill.color = 0xFF0098F0.toInt(); c.drawRect(0f, 116f, W, 120f, fill)
        c.drawText("Hub", 18f, 90f, title)
    }

    // ---- touch: pages follow the finger, then settle in 250 ms

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var from = 0f; private var dragging = false
    private var settle: ValueAnimator? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        speed.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { speed.clear(); speed.addMovement(e); x0 = e.x; y0 = e.y; from = pane; dragging = settle?.isRunning == true; settle?.cancel(); from = pane }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.x - x0) > SLOP && abs(e.x - x0) > abs(e.y - y0)) { dragging = true; x0 = e.x }
                if (dragging) { pane = (from - (e.x - x0) / W).coerceIn(-1f, lastPane.toFloat()); invalidate() }
            }
            MotionEvent.ACTION_UP -> if (dragging) {
                speed.computeCurrentVelocity(1000)
                val v = -speed.xVelocity / W
                val to = when { v > .6f -> kotlin.math.floor(pane) + 1; v < -.6f -> kotlin.math.ceil(pane) - 1; else -> pane.roundToInt().toFloat() }
                slide(to.coerceIn(-1f, lastPane.toFloat()))
            } else if (abs(e.y - y0) < SLOP) tap(e.x, e.y)
            MotionEvent.ACTION_CANCEL -> slide(pane.roundToInt().toFloat())
        }
        return true
    }

    private fun slide(to: Float) {
        settle?.cancel()
        settle = ValueAnimator.ofFloat(pane, to).apply {
            duration = 250; interpolator = PathInterpolator(.215f, .61f, .355f, 1f)
            addUpdateListener { pane = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun tap(x: Float, y: Float) {
        when {
            pane < 0f -> return
            pane == 0f -> frames.take(4).forEachIndexed { n, f ->
                val r = frameRect(n)
                if (r.contains(x, y)) {
                    if (y > r.bottom - 44f && x > r.right - 60f) { tasks.close(f.taskId); frames = frames - f; invalidate() }
                    else AppLift.work.execute { tasks.open(f.taskId) }
                    return
                }
            }
            else -> {
                val col = ((x - 22f) / 135f).toInt(); val row = ((y - 45f) / 179f).toInt()
                if (col !in 0 until COLS || row !in 0 until PER_PAGE / COLS) return
                val a = apps.getOrNull((pane.roundToInt() - 1) * PER_PAGE + row * COLS + col) ?: return
                context.getSystemService(LauncherApps::class.java).startMainActivity(a.info.componentName, a.info.user, null, null)
            }
        }
    }

    private companion object {
        const val W = 720f; const val H = 720f
        const val COLS = 5; const val PER_PAGE = 15; const val ICON = 104; const val SLOP = 12f
    }
}
