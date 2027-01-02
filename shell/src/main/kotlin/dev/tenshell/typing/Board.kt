package dev.tenshell.typing

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.TextUtils
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.OverScroller
import dev.tenshell.kit.Slide
import dev.tenshell.ui.Look
import kotlin.math.abs

/** The panel at the bottom of the screen while typing: word predictions, accents, Chinese or the Sym page. */
class Board(context: Context, private val t: Typist) : View(context) {
    private enum class What { NONE, WORDS, ACCENTS, CHINESE, SYM }
    private class Skin(val ground: Int, val typed: Int, val rest: Int, val better: Int, val key: Int, val function: Int, val pressed: Int, val rule: Int, val sign: Int, val letter: Int, val accent: Int)
    private val dark = Skin(0xFF282828.toInt(), 0xFFFAFAFA.toInt(), 0xFFB1B1B1.toInt(), 0xFF9EDB9E.toInt(), 0xFF262626.toInt(), 0xFF191919.toInt(), Look.ACCENT, 0xFF676F73.toInt(), -1, 0xFF999999.toInt(), 0xFFF0F0F0.toInt())
    private val bright = Skin(0xFFF7F7F7.toInt(), 0xFF323232.toInt(), 0xFF969696.toInt(), 0xFF779933.toInt(), -1, 0xFFE6E6E6.toInt(), 0xFF0096CE.toInt(), 0xFFBCC5C9.toInt(), 0xFF323232.toInt(), 0xFF646464.toInt(), 0xFF323232.toInt())
    private var skin = dark

    private var what = What.NONE
    private var words = emptyList<String>(); private var typed = ""; private var better = false; private var lit = -1; private var chosen = false
    private var signs = emptyList<String>(); private var sign = 0
    private var picks = emptyList<Pinyin.Pick>(); private var pick = 0
    private var page = 1; private var key: Char? = null
    /** True while the full list of Chinese choices is open, in rows of five. */
    var tray = false; private set
    private var trayAt = 0f

    val slide = Slide { invalidate(); moved() }
    var moved: () -> Unit = {}
    /** Called when that list is opened or closed. */
    var grown: () -> Unit = {}

    private val fill = Paint(); private val word = Look.text(32f, Look.regular, 0, Paint.Align.CENTER); private val large = Look.text(38.4f, Look.regular, 0, Paint.Align.CENTER); private val small = Look.text(28.4f, Look.regular, 0)
    private val shade = Paint().apply { shader = LinearGradient(0f, 0f, 0f, SHADE, intArrayOf(0, 0x0F000000, 0x3D000000), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP) }

    fun restyle() { skin = if (Look.colors(context).bright) bright else dark; invalidate() }

    val blank get() = what == What.WORDS && words.isEmpty()
    /** True when the panel shows one row and can stay open while it is empty. */
    val rests get() = what == What.WORDS || what == What.ACCENTS || what == What.CHINESE

    /**
     * Updates the content and returns its height. The old content stays visible while the panel slides away.
     * With [rest], a panel without content stays open as an empty row.
     */
    fun look(rest: Boolean = false): Int {
        val now = when { t.page > 0 -> What.SYM; t.accents.isNotEmpty() -> What.ACCENTS; t.composing.isNotEmpty() && t.picks.isNotEmpty() -> What.CHINESE; t.words.isNotEmpty() -> What.WORDS; else -> What.NONE }
        if (now != What.CHINESE) { tray = false; trayAt = 0f }
        if (now == What.NONE) {
            if (!rest) return 0
            what = What.WORDS; words = emptyList(); typed = ""; lit = -1; chosen = false; better = false; invalidate(); return ROW
        }
        what = now
        when (now) {
            What.WORDS -> { words = t.words; typed = t.typed; lit = t.lit; chosen = t.chosen; better = t.corrects }
            What.ACCENTS -> { signs = t.accents; sign = t.accent }
            What.CHINESE -> { if (picks !== t.picks) { trayAt = 0f; roll.forceFinished(true) }; picks = t.picks; pick = t.pick }
            else -> { page = t.page; key = t.pressed }
        }
        invalidate()
        return when (now) { What.SYM -> SYM; What.ACCENTS -> Accents.rows(signs.size).size * ROW; What.CHINESE -> if (tray) TRAY else ROW; else -> ROW }
    }

    private val top get() = height - slide.at
    override fun onDraw(c: Canvas) {
        val tall = slide.at; if (tall <= 0f || what == What.NONE) return
        val y = top
        shade.alpha = (255 * (tall / SHADE).coerceAtMost(1f)).toInt(); c.save(); c.translate(0f, y - SHADE); c.drawRect(0f, 0f, W, SHADE, shade); c.restore()
        fill.color = if (what == What.SYM) if (skin === dark) 0xFF323232.toInt() else skin.ground else skin.ground; c.drawRect(0f, y, W, height.toFloat(), fill)
        c.save(); c.clipRect(0f, y, W, height.toFloat()); c.translate(0f, y)
        when (what) { What.WORDS -> words(c); What.ACCENTS -> accents(c); What.CHINESE -> chinese(c); else -> sym(c) }
        c.restore()
        if (what != What.SYM) { fill.color = 0x40808080; c.drawRect(0f, y, W, y + 1, fill) }
    }

    private fun lit(c: Canvas, x: Float, y: Float, w: Float, h: Float) { fill.color = skin.pressed; c.drawRect(x, y, x + w, y + h, fill) }

    private fun words(c: Canvas) {
        for ((n, s) in words.withIndex()) {
            val x = n * 240f; val on = n == down || chosen && n == lit
            if (on) lit(c, x, 1f, 240f, ROW - 1f)
            word.color = if (on) -1 else if (n == lit && better) skin.better else if (s == typed) skin.typed else skin.rest
            // A long word is narrowed before it is cut off.
            val wide = word.measureText(s); word.textScaleX = (224f / wide).coerceIn(.72f, 1f)
            c.drawText(TextUtils.ellipsize(s, word, 226f, TextUtils.TruncateAt.START).toString(), x + 120f, 61f, word); word.textScaleX = 1f
        }
    }

    private fun accents(c: Canvas) {
        var n = 0
        for ((r, many) in Accents.rows(signs.size).withIndex()) { val w = W / many
            for (i in 0 until many) { val on = if (down >= 0) n == down else n == sign; if (on) lit(c, i * w, r * ROW + 1f, w, ROW - 1f); large.color = if (on) -1 else skin.accent; c.drawText(signs[n], (i + .5f) * w, r * ROW + 64f, large); n++ } }
    }

    private fun chinese(c: Canvas) {
        if (tray) {
            val from = (trayAt / ROW).toInt()
            for (n in from * 5 until minOf(picks.size, (from + 6) * 5)) cell(c, n, TRAY_X + n % 5 * TRAY_W, n / 5 * ROW - trayAt, TRAY_W)
            return
        }
        val first = pick / 5 * 5
        for (n in first until minOf(picks.size, first + 5)) cell(c, n, (n - first) * 120f, 0f, 120f)
        if (picks.size > 5) { if (down == MORE) lit(c, 600f, 1f, 120f, ROW - 1f); Look.icon(c, "caret-up-bold", 660f, 51f, 36f, if (down == MORE) -1 else skin.rest) }
    }
    private fun cell(c: Canvas, n: Int, x: Float, y: Float, w: Float) {
        val on = if (down >= 0) n == down else n == pick; if (on) lit(c, x, y + 1, w, ROW - 1f)
        val s = picks[n].text; word.color = if (on) -1 else skin.typed; word.textScaleX = ((w - 8) / word.measureText(s)).coerceIn(.5f, 1f); c.drawText(TextUtils.ellipsize(s, word, w - 6, TextUtils.TruncateAt.END).toString(), x + w / 2, y + 61f, word); word.textScaleX = 1f
    }

    private fun sym(c: Canvas) {
        for ((r, row) in Symbols.rows.withIndex()) {
            val y = r * SYM_ROW; fill.color = skin.rule; c.drawRect(0f, y, W, y + 9, fill)
            for ((i, k) in row.withIndex()) {
                val x0 = edge(i); val x1 = edge(i + 1); val on = k == key; val works = k !in "\b\n\t"
                fill.color = if (on) skin.pressed else if (works) skin.key else skin.function; c.drawRect(x0 + 1, y + 10, x1 - 1, y + SYM_ROW - 1, fill)
                val x = (x0 + x1) / 2; val ink = if (on) -1 else skin.sign
                when (k) {
                    '\b' -> Look.icon(c, "backspace", x, y + 58, 44f, ink)
                    '\n' -> Look.icon(c, "arrow-elbow-down-left", x, y + 58, 44f, ink)
                    '\t' -> { word.color = ink; c.drawText("$page/${Symbols.count}", x, y + 69, word) }
                    else -> {
                        large.color = ink; Symbols.of(page, k)?.let { c.drawText(it, x, y + 78, large) }
                        if (k != '$') { small.color = if (on) -1 else skin.letter; small.textAlign = if (i < 5) Paint.Align.LEFT else Paint.Align.RIGHT; c.drawText(k.uppercase(), if (i < 5) x0 + 4 else x1 - 4, y + 34, small) }
                    }
                }
            }
        }
    }
    private fun edge(i: Int) = if (i == 0) 0f else if (i == 10) W else 67f + (i - 1) * 73f

    // ---- Touch

    /** The pressed cell. */
    private var down = -1
        set(n) { if (field != n) { field = n; invalidate() } }
    private var y0 = 0f; private var from = 0f; private var rolling = false
    private val roll = OverScroller(context); private val speed = VelocityTracker.obtain(); private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val rub = object : Runnable { override fun run() { t.cell(KeyEvent.KEYCODE_DEL); postDelayed(this, 60) } }

    private fun at(x: Float, y: Float): Int {
        val v = y - top; if (v < 0 || x < 0 || x >= W) return -1
        return when (what) {
            What.WORDS -> (x / 240).toInt().takeIf { it < words.size } ?: -1
            What.ACCENTS -> { val rows = Accents.rows(signs.size); val r = (v / ROW).toInt(); if (r >= rows.size) -1 else rows.take(r).sum() + (x / (W / rows[r])).toInt().coerceAtMost(rows[r] - 1) }
            What.CHINESE -> if (tray) ((v + trayAt) / ROW).toInt().let { r -> (r * 5 + ((x - TRAY_X) / TRAY_W).toInt().coerceIn(0, 4)).takeIf { it < picks.size } ?: -1 } else if (x >= 600) MORE.takeIf { picks.size > 5 } ?: -1 else (pick / 5 * 5 + (x / 120).toInt()).takeIf { it < picks.size } ?: -1
            else -> { val r = (v / SYM_ROW).toInt().coerceAtMost(2); r * 10 + (if (x < 67) 0 else 1 + ((x - 67) / 73).toInt()).coerceAtMost(9) }
        }
    }
    private fun symbol(n: Int): Char? = if (n < 0) null else Symbols.rows[n / 10][n % 10]
    private val most get() = ((picks.size + 4) / 5 * ROW - TRAY).coerceAtLeast(0).toFloat()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        speed.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { if (e.y < top) return false; speed.clear(); speed.addMovement(e); y0 = e.y; from = trayAt; rolling = !roll.isFinished; roll.forceFinished(true); down = if (rolling) -1 else at(e.x, e.y); pressing() }
            MotionEvent.ACTION_MOVE -> {
                if (tray && !rolling && abs(e.y - y0) > slop) { rolling = true; down = -1; y0 = e.y; from = trayAt }
                if (rolling && tray) { trayAt = (from + y0 - e.y).coerceIn(0f, most); invalidate() } else { val n = at(e.x, e.y); if (n != down) { down = n; pressing() } }
            }
            MotionEvent.ACTION_UP -> { removeCallbacks(rub); val n = down; down = -1; if (rolling) { speed.computeCurrentVelocity(1000); roll.fling(0, trayAt.toInt(), 0, -speed.yVelocity.toInt(), 0, 0, 0, most.toInt()); postInvalidateOnAnimation(); rolling = false } else if (n >= 0) take(n) }
            MotionEvent.ACTION_CANCEL -> { removeCallbacks(rub); down = -1; rolling = false; t.hold(null) }
        }
        return true
    }
    private fun pressing() { if (what != What.SYM) return; removeCallbacks(rub); val k = symbol(down); t.hold(k); if (k == '\b') { t.cell(KeyEvent.KEYCODE_DEL); postDelayed(rub, 400) } }
    private fun take(n: Int) {
        when (what) {
            What.WORDS -> t.take(n)
            What.ACCENTS -> t.takeAccent(n)
            What.CHINESE -> if (n == MORE) { tray = true; trayAt = 0f; grown() } else t.takePick(n)
            What.SYM -> when (val k = symbol(n)) { null -> {}; '\t' -> { t.hold(null); t.turnPage(false) }; '\b' -> t.hold(null); '\n' -> { t.hold(null); t.closePage(); t.cell(KeyEvent.KEYCODE_ENTER) }; else -> t.symbol(k, false) }
            else -> {}
        }
    }
    override fun computeScroll() { if (tray && roll.computeScrollOffset()) { trayAt = roll.currY.toFloat(); postInvalidateOnAnimation() } }

    companion object {
        const val W = 720f; const val ROW = 101; const val SYM = 321; const val TRAY = 404; const val SHADE = 29f; const val TALL = 440
        private const val SYM_ROW = 107f; private const val MORE = 1000; private const val TRAY_X = 16f; private const val TRAY_W = 137.6f
    }
}

/** An indicator at the top right over the status bar. Shows Shift or Alt once or locked, and a new language. */
class Mark(context: Context) : View(context) {
    var shift = Hold.OFF; var alt = Hold.OFF; var language = ""
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val name = Look.text(18f, Look.semibold, -1, Paint.Align.CENTER)
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(26f, 0f, 9f, 0x66000000) }
    private val square = android.graphics.RectF(0f, 0f, 40f, 40f)
    private val arrow = outline(30f, 27f); private val low = outline(25f, 22f)
    /** A 3 px arrow outline, made of an outer and an inner shape. */
    private fun outline(foot: Float, inner: Float) = android.graphics.Path().apply {
        fillType = android.graphics.Path.FillType.EVEN_ODD
        moveTo(20.5f, 6.8f); lineTo(30.4f, 20f); lineTo(25f, 20f); lineTo(25f, foot); lineTo(16f, foot); lineTo(16f, 20f); lineTo(10.6f, 20f); close()
        moveTo(20.5f, 12.3f); lineTo(24.3f, 17.8f); lineTo(22f, 17.8f); lineTo(22f, inner); lineTo(19f, inner); lineTo(19f, 17.8f); lineTo(16.7f, 17.8f); close()
    }
    val any get() = shift != Hold.OFF || alt != Hold.OFF || language.isNotEmpty()
    override fun onDraw(c: Canvas) {
        if (!any) return
        val locked = language.isEmpty() && (shift == Hold.LOCKED || alt == Hold.LOCKED)
        c.translate(width - 48f, 8f)
        c.save(); c.clipOutRect(square); c.drawRect(square, shade); c.restore()
        fill.color = if (locked) 0xCC0092CC.toInt() else 0xCC000000.toInt(); c.drawRect(square, fill)
        if (language.isNotEmpty() || alt != Hold.OFF) { c.drawText(language.ifEmpty { "ALT" }, 20f, 26f, name); return }
        fill.color = if (locked) -1 else Look.ACCENT; c.drawPath(if (locked) low else arrow, fill)
        if (locked) c.drawRect(16f, 27f, 25f, 30f, fill)
    }
}
