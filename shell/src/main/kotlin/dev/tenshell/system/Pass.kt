package dev.tenshell.system

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import dev.tenshell.ui.Look

/**
 * BlackBerry's password page. What is typed is handed to Android's own pad, which stays under it
 * and does the asking; nothing is kept here.
 */
class Pass(context: Context, private val pad: Pad, private val leave: () -> Unit, private val emergency: () -> Unit) : View(context) {
    /** How much of the page is there: 0 is the padlock on the dark wallpaper that the finger uncovers. */
    var page = 0f
        set(v) { field = v; invalidate() }

    /** Each key as it is and as it is with Alt: a PIN takes the figures without it. */
    private val typed = ArrayList<Pair<Char, Char>>()
    private var seen = false; private var last = 0L; private var lit = 0L; private var waiting = false
    private var shift = false; private var alt = false
    /** The red band's words. */
    private var wrong: String? = null
    private var at = FIELD; private var pressed = -1; private var rolling = false
    private val figures get() = pad.kind != Pad.WORDS

    fun fresh() { typed.clear(); seen = false; wrong = null; waiting = false; at = FIELD; rolling = false; shift = false; alt = false; lit = System.currentTimeMillis(); invalidate() }

    /** Android's word after the pad was asked. */
    fun refused(word: String) { typed.clear(); waiting = false; wrong = word; lit = System.currentTimeMillis(); invalidate() }
    fun told(word: String?) { if (word != null || waiting.not() && wrong != null && typed.isEmpty()) { wrong = word ?: wrong; invalidate() } }

    private fun send() {
        if (typed.isEmpty() || waiting) return
        waiting = true
        pad.enter(typed.map { if (figures) it.second else it.first }.toCharArray()); typed.clear(); invalidate()
    }

    // ---- keys

    fun key(code: Int, e: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> shift = !shift
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> alt = !alt
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ENDCALL, KeyEvent.KEYCODE_ESCAPE -> leave()
            KeyEvent.KEYCODE_DEL -> { if (e.isAltPressed || alt) typed.clear() else typed.removeLastOrNull(); last = 0; alt = false }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (rolling && at != FIELD) press(at) else send()
            KeyEvent.KEYCODE_DPAD_CENTER -> if (at == FIELD) send() else press(at)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                rolling = true
                at = when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> if (at == CANCEL || at == OK) FIELD else HELP
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (at == HELP) FIELD else if (at == EYE) OK else if (at == FIELD) CANCEL else at
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (at == FIELD) EYE else if (at == CANCEL && typed.isNotEmpty()) OK else at
                    else -> if (at == EYE) FIELD else if (at == OK) CANCEL else at
                }
            }
            else -> {
                val map = e.keyCharacterMap; val meta = e.metaState
                fun of(m: Int) = map.get(code, m).let { if (it and KeyCharacterMap.COMBINING_ACCENT != 0) 0 else it }
                val withAlt = of(KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON)
                val own = if (alt || e.isAltPressed) withAlt else of(if (shift || e.isShiftPressed) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else meta)
                val number = map.getNumber(code).takeIf { it.isDigit() } ?: withAlt.toChar().takeIf { it.isDigit() } ?: own.toChar().takeIf { it.isDigit() }
                if (own == 0 || figures && number == null) return true
                typed += own.toChar() to (number ?: own.toChar()); last = System.currentTimeMillis(); lit = last; shift = false; alt = false; at = FIELD; rolling = false
            }
        }
        invalidate(); return true
    }

    private fun press(what: Int) {
        when (what) { CANCEL -> leave(); OK -> send(); EYE -> { seen = !seen; invalidate() }; HELP -> emergency() }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (page < 1f) return true
        val dy = if (wrong != null) 59f else 0f
        val on = when {
            e.y in 40f..108f && e.x > 520f -> HELP
            e.y in 312f + dy..386f + dy && e.x > 612f -> EYE
            e.y in 406f + dy..484f + dy -> if (e.x < 360f) CANCEL else if (typed.isNotEmpty()) OK else -1
            else -> -1
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = on; rolling = false }
            MotionEvent.ACTION_MOVE -> if (on != pressed) pressed = -1
            MotionEvent.ACTION_UP -> { val p = pressed; pressed = -1; if (p == on) press(p) }
            MotionEvent.ACTION_CANCEL -> pressed = -1
        }
        invalidate(); return true
    }

    // ---- drawing

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shade = Paint().apply { shader = LinearGradient(0f, 113f, 0f, 780f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP) }
    private val title = Look.text(46f, Look.regular, Color.WHITE)
    private val help = Look.text(22f, Look.regular, Color.WHITE, Paint.Align.RIGHT)
    private val word = Look.text(30f, Look.regular, Color.WHITE)
    private val band = Look.text(27f, Look.regular, Color.WHITE)
    private val name = Look.text(27f, Look.semibold, Color.WHITE, Paint.Align.CENTER)
    private val box = RectF(0f, 0f, 720f, 720f)

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        fill.shader = null; fill.color = Color.BLACK; fill.alpha = 117; box.set(0f, 0f, 720f, 720f)
        Look.wallpaper?.let { c.drawBitmap(it, null, box, fill) }
        if (page < 1f) padlock(c, ((1 - page) * 77).toInt())
        if (page <= 0f) return
        shade.alpha = (page * 255).toInt(); c.drawRect(box, shade)
        val layer = c.saveLayerAlpha(box, (page * 255).toInt())
        val now = System.currentTimeMillis(); val rolls = rolling
        if (rolls && at == HELP || pressed == HELP) { fill.color = Look.FOCUS; c.drawRect(524f, 46f, 712f, 94f, fill) }
        Look.icon(c, "phone-fill", 563f, 69f, 30f, 0xFFE60000.toInt()); c.drawText("Emergency", 701f, 78f, help)
        c.drawText(if (pad.kind == Pad.SIM) "Enter SIM card PIN" else "Enter device password", 40f, 285f, title)
        val w = wrong; var y = 321f
        if (w != null) { fill.color = 0xFFFF0000.toInt(); c.drawRect(39f, 321f, 681f, 372f, fill); c.drawText(Look.short(w, band, 624f).toString(), 47f, 357f, band); y = 380f }
        fill.color = 0xFF202020.toInt(); c.drawRect(39f, y, 681f, y + 56f, fill)
        line.strokeWidth = 2f; line.color = 0xFF009DDC.toInt()
        if (rolls && at == FIELD) c.drawRect(40f, y + 1f, 680f, y + 55f, line)
        // The last key stands for a moment, the rest are dots.
        var x = 56f; val fresh = now - last < 1000
        for ((n, k) in typed.withIndex()) {
            if (x > 610f) break
            val d = (if (figures) k.second else k.first).toString()
            if (seen || fresh && n == typed.size - 1) { c.drawText(d, x, y + 38f, word); x += word.measureText(d) } else { fill.color = Color.WHITE; c.drawCircle(x + 6f, y + 29f, 4f, fill); x += 15.7f }
        }
        if (!waiting && (now - lit) / 1000 % 2 == 0L) c.drawLine(x, y + 11f, x, y + 46f, line)
        postInvalidateDelayed(if (fresh && typed.isNotEmpty()) 250 else 1000 - (now - lit) % 1000)
        if (rolls && at == EYE || pressed == EYE) { fill.color = Look.FOCUS; c.drawRect(626f, y, 681f, y + 56f, fill) }
        eye(c, 653f, y + 28f)
        button(c, 39f, 355f, y + 96f, "Cancel", true, pressed == CANCEL || rolls && at == CANCEL)
        button(c, 365f, 681f, y + 96f, "OK", typed.isNotEmpty(), pressed == OK || rolls && at == OK)
        c.restoreToCount(layer)
    }

    private fun button(c: Canvas, x0: Float, x1: Float, y: Float, t: String, on: Boolean, under: Boolean) {
        fill.shader = if (under) LinearGradient(0f, y, 0f, y + 56f, 0xFF0A86B6.toInt(), 0xFF07587A.toInt(), Shader.TileMode.CLAMP)
        else LinearGradient(0f, y, 0f, y + 56f, if (on) 0xFF323232.toInt() else 0xFF1F1F1F.toInt(), if (on) 0xFF282828.toInt() else 0xFF191919.toInt(), Shader.TileMode.CLAMP)
        fill.color = Color.BLACK; c.drawRoundRect(x0, y, x1, y + 56f, 4f, 4f, fill); fill.shader = null
        name.color = if (on) 0xFFF0F0F0.toInt() else 0xFF6A6A6A.toInt(); c.drawText(t, (x0 + x1) / 2, y + 37f, name)
    }

    private fun eye(c: Canvas, x: Float, y: Float) {
        line.color = Color.WHITE; line.strokeWidth = 3f; c.drawCircle(x, y, 14.5f, line)
        line.strokeWidth = 2.5f; val p = Path(); p.moveTo(x - 10f, y); p.quadTo(x, y - 11f, x + 10f, y); p.quadTo(x, y + 11f, x - 10f, y); c.drawPath(p, line)
        fill.color = Color.WHITE; c.drawCircle(x, y, 3.6f, fill)
        if (seen) c.drawLine(x - 9f, y + 9f, x + 9f, y - 9f, line)
    }

    private fun padlock(c: Canvas, alpha: Int) {
        fill.color = Color.WHITE; fill.alpha = alpha
        val p = Path().apply { fillType = Path.FillType.EVEN_ODD; addRoundRect(330f, 567f, 390f, 619f, 4f, 4f, Path.Direction.CW); addCircle(360f, 590f, 6.5f, Path.Direction.CW) }
        c.drawPath(p, fill)
        line.color = Color.WHITE; line.alpha = alpha; line.strokeWidth = 7f
        val s = Path().apply { moveTo(338.5f, 567f); lineTo(338.5f, 548f); arcTo(RectF(338.5f, 526.5f, 381.5f, 569.5f), 180f, 180f); lineTo(381.5f, 567f) }; c.drawPath(s, line)
    }

    private companion object { const val FIELD = 0; const val EYE = 1; const val CANCEL = 2; const val OK = 3; const val HELP = 4 }
}
