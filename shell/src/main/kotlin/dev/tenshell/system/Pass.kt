package dev.tenshell.system

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import dev.tenshell.ui.Look

/**
 * BlackBerry's password page, and for a PIN the same with a number pad in the manner of its dial
 * pad, each figure beside the key that types it. What is typed is handed to Android's own pad,
 * which stays under it and does the asking; nothing is kept here.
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
    /** The key that gives each figure, from the keyboard itself; a figure with a key of its own needs none. */
    private val hints = arrayOfNulls<String>(10)
    private var hinted = false
    private fun hint(map: KeyCharacterMap) {
        if (hinted) return
        for (code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
            val d = map.get(code, KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON).toChar()
            if (d.isDigit() && hints[d - '0'] == null) { hints[d - '0'] = map.getDisplayLabel(code).toString(); hinted = true }
        }
    }
    init { for (id in InputDevice.getDeviceIds()) InputDevice.getDevice(id)?.let { if (it.keyboardType == InputDevice.KEYBOARD_TYPE_ALPHABETIC && !it.isVirtual) hint(it.keyCharacterMap) } }

    /** Twice refused in a row: the PIN may have another length by now, no longer a slip of the finger. */
    private var slips = 0
    /** The length of the PIN that opened it last, if it was six: then the sixth figure sends by itself, as with Android's own. */
    private val kept = context.createDeviceProtectedStorageContext().getSharedPreferences("lock", 0)
    private var sent = 0
    /** It was the right one. */
    fun done() { slips = 0; if (figures && sent > 0) kept.edit().putBoolean("six", sent == 6).apply(); sent = 0; typed.clear() }
    private var struck = -1; private var struckAt = 0L

    fun fresh() { pad.fresh(); typed.clear(); seen = false; wrong = null; waiting = false; at = FIELD; rolling = false; shift = false; alt = false; lit = System.currentTimeMillis(); invalidate() }

    /** Android's word after the pad was asked. */
    fun refused(word: String) { if (sent == 6 && ++slips >= 2) kept.edit().putBoolean("six", false).apply(); sent = 0; typed.clear(); waiting = false; wrong = word; lit = System.currentTimeMillis(); invalidate() }
    fun told(word: String?) { if (word != null || waiting.not() && wrong != null && typed.isEmpty()) { wrong = word ?: wrong; invalidate() } }

    private fun send() {
        if (typed.isEmpty() || waiting) return
        waiting = true; sent = typed.size
        pad.enter(typed.map { if (figures) it.second else it.first }.toCharArray()); typed.clear(); invalidate()
    }

    // ---- keys

    /** A key that types a figure, while a PIN is asked for: it opens the page from the clock and is the first one. */
    fun figure(code: Int, e: KeyEvent): Boolean = figures && e.repeatCount == 0 && !e.isAltPressed && e.isPrintingKey &&
        (e.keyCharacterMap.getNumber(code).isDigit() || e.keyCharacterMap.get(code, KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON).toChar().isDigit())

    fun key(code: Int, e: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> shift = !shift
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> alt = !alt
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ENDCALL, KeyEvent.KEYCODE_ESCAPE -> leave()
            KeyEvent.KEYCODE_DEL -> { if (figures && e.repeatCount == 0) click(); if (e.isAltPressed || alt) typed.clear() else typed.removeLastOrNull(); last = 0; alt = false }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (rolling && at != FIELD && at < ONE) press(at) else send()
            KeyEvent.KEYCODE_DPAD_CENTER -> if (at == FIELD) send() else press(at)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                rolling = true
                at = if (figures) step(code) else when (code) {
                    KeyEvent.KEYCODE_DPAD_UP -> if (at == CANCEL || at == OK) FIELD else HELP
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (at == HELP) FIELD else if (at == EYE) OK else if (at == FIELD) CANCEL else at
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (at == FIELD) EYE else if (at == CANCEL && typed.isNotEmpty()) OK else at
                    else -> if (at == EYE) FIELD else if (at == OK) CANCEL else at
                }
            }
            else -> {
                // A key held a little long is one figure, not three.
                if (e.repeatCount > 0) return true
                val map = e.keyCharacterMap; val meta = e.metaState
                fun of(m: Int) = map.get(code, m).let { if (it and KeyCharacterMap.COMBINING_ACCENT != 0) 0 else it }
                val withAlt = of(KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON)
                val own = if (alt || e.isAltPressed) withAlt else of(if (shift || e.isShiftPressed) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else meta)
                val number = map.getNumber(code).takeIf { it.isDigit() } ?: withAlt.toChar().takeIf { it.isDigit() } ?: own.toChar().takeIf { it.isDigit() }
                if (own == 0 || figures && number == null) return true
                shift = false; alt = false; at = FIELD; rolling = false
                if (figures && number != null) { struck = ONE + (number - '1').let { if (it < 0) 10 else it }; struckAt = SystemClock.uptimeMillis(); postInvalidateDelayed(130) }
                put(own.toChar(), number ?: own.toChar())
            }
        }
        invalidate(); return true
    }

    private fun put(own: Char, number: Char) {
        if (waiting) return
        if (figures) { wrong = null; click() }
        typed += own to number; last = System.currentTimeMillis(); lit = last
        if (figures && pad.kind == Pad.FIGURES && typed.size == 6 && kept.getBoolean("six", false)) send()
    }
    /** By the trackpad over the pad: three by four, the lowest row without its left. */
    private fun step(code: Int): Int {
        val n = at - ONE
        return when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> if (at == CANCEL) ONE + 10 else if (at == OK) ONE + 11 else if (n in 0..2) (if (n == 2) EYE else FIELD) else if (n >= 3) at - 3 else HELP
            KeyEvent.KEYCODE_DPAD_DOWN -> if (at == HELP) FIELD else if (at == FIELD) ONE else if (at == EYE) ONE + 2 else if (n == 6) ONE + 10 else if (n in 0..8) at + 3 else if (n == 10) CANCEL else if (n == 11) (if (typed.isEmpty()) CANCEL else OK) else at
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (at == FIELD) EYE else if (at == CANCEL && typed.isNotEmpty()) OK else if (n >= 0 && n % 3 < 2) at + 1 else at
            else -> if (at == EYE) FIELD else if (at == OK) CANCEL else if (n >= 0 && n % 3 > 0 && n != 10) at - 1 else at
        }
    }
    /** Each figure as it is typed, as on Android's own pad; silent where the phone's touch sounds are off. */
    private fun click() = playSoundEffect(SoundEffectConstants.CLICK)
    private fun erase() { click(); typed.removeLastOrNull(); last = 0; invalidate() }
    private val empty = Runnable { typed.clear(); invalidate() }

    private fun press(what: Int) {
        when (what) {
            in ONE..ONE + 11 -> { val d = "123456789 0<"[what - ONE]; if (d == '<') erase() else if (d != ' ') put(d, d); invalidate() }
            CANCEL -> leave(); OK -> send(); EYE -> { seen = !seen; invalidate() }; HELP -> emergency() }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (page < 1f) return true
        val dy = if (wrong != null) 59f else 0f
        val on = if (figures) when {
            e.y in 40f..104f && e.x > 520f -> HELP
            e.y in BOX - 6f..BOX + 62f -> if (e.x > 612f) EYE else -1
            e.y in GRID..GRID + 4 * ROW -> (ONE + ((e.y - GRID) / ROW).toInt().coerceAtMost(3) * 3 + ((e.x - 39f) / CELL).toInt().coerceIn(0, 2)).takeIf { it != ONE + 9 } ?: -1
            e.y >= GRID + 4 * ROW -> if (e.x < 360f) CANCEL else if (typed.isNotEmpty()) OK else -1
            else -> -1
        } else when {
            e.y in 40f..108f && e.x > 520f -> HELP
            e.y in 312f + dy..386f + dy && e.x > 612f -> EYE
            e.y in 406f + dy..484f + dy -> if (e.x < 360f) CANCEL else if (typed.isNotEmpty()) OK else -1
            else -> -1
        }
        when (e.actionMasked) {
            // A figure counts as the finger comes down, as on the dial pad.
            MotionEvent.ACTION_DOWN -> { pressed = on; rolling = false; if (on >= ONE) { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); press(on); if (on == ONE + 11) postDelayed(empty, 500) } }
            MotionEvent.ACTION_MOVE -> if (on != pressed) { pressed = -1; removeCallbacks(empty) }
            MotionEvent.ACTION_UP -> { val p = pressed; pressed = -1; removeCallbacks(empty); if (p == on && p < ONE) press(p) }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; removeCallbacks(empty) }
        }
        invalidate(); return true
    }

    // ---- drawing

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shade = Paint().apply { shader = LinearGradient(0f, 113f, 0f, 780f, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP) }
    private val title = Look.text(47.7f, Look.regular, Color.WHITE)
    private val help = Look.text(24.3f, Look.regular, Color.WHITE, Paint.Align.RIGHT)
    private val word = Look.text(30f, Look.regular, Color.WHITE)
    private val band = Look.text(28f, Look.regular, Color.WHITE)
    private val name = Look.text(28f, Look.semibold, Color.WHITE, Paint.Align.CENTER)
    private val box = RectF(0f, 0f, 720f, 720f)

    private fun floor(c: Canvas) {
        c.drawColor(Color.BLACK)
        fill.shader = null; fill.color = Color.BLACK; fill.alpha = 117; box.set(0f, 0f, 720f, 720f)
        Look.wallpaper?.let { c.drawBitmap(it, null, box, fill) }
    }
    /** What lies behind the words. */
    fun ground(c: Canvas) { floor(c); c.drawRect(box, shade) }

    override fun onDraw(c: Canvas) {
        floor(c)
        if (page < 1f) padlock(c, ((1 - page) * 77).toInt())
        if (page <= 0f) return
        c.drawRect(box, shade)
        val now = System.currentTimeMillis(); val rolls = rolling
        if (rolls && at == HELP || pressed == HELP) { fill.color = Look.FOCUS; c.drawRect(524f, 46f, 712f, 94f, fill) }
        Look.icon(c, "phone-fill", 551f, 69.5f, 34f, 0xFFE60000.toInt()); c.drawText("Emergency", 701f, 78f, help)
        val w = wrong; var y = if (figures) BOX else 321f
        // Over the pad there is no room for both: what was wrong stands in the title's place.
        if (!figures || w == null) c.drawText(if (pad.kind == Pad.SIM) "Enter SIM card PIN" else if (figures) "Enter PIN" else "Enter device password", 40f, if (figures) 147f else 285f, title)
        if (w != null && figures) { fill.color = 0xFFFF0000.toInt(); c.drawRect(39f, 106f, 681f, 157f, fill); c.drawText(Look.short(w, band, 624f).toString(), 47f, 142f, band) }
        else if (w != null) { fill.color = 0xFFFF0000.toInt(); c.drawRect(39f, 321f, 681f, 372f, fill); c.drawText(Look.short(w, band, 624f).toString(), 47f, 357f, band); y = 380f }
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
        val low = if (figures) GRID + 4 * ROW + 14f else y + 96f
        if (figures) grid(c)
        button(c, 39f, 355f, low, "Cancel", true, pressed == CANCEL || rolls && at == CANCEL)
        button(c, 365f, 681f, low, "OK", typed.isNotEmpty(), pressed == OK || rolls && at == OK)
    }

    private val digit = Look.text(58f, Look.regular, Color.WHITE, Paint.Align.CENTER); private val letter = Look.text(28f, Look.regular, 0xFF969696.toInt())
    private fun grid(c: Canvas) {
        val hit = if (SystemClock.uptimeMillis() - struckAt < 120) struck else -1
        for (n in 0..11) {
            if (n == 9) continue
            val x = 39f + n % 3 * CELL; val y = GRID + n / 3 * ROW; val on = pressed == ONE + n || hit == ONE + n || rolling && at == ONE + n
            if (on) { fill.color = Look.FOCUS; c.drawRect(x + 2f, y + 2f, x + CELL - 2f, y + ROW - 2f, fill) }
            if (n == 11) { Look.icon(c, "backspace-fill", x + CELL / 2, y + ROW / 2, 48f, if (on) Color.WHITE else 0xFF8F8F8F.toInt(), if (typed.isEmpty()) .4f else 1f); continue }
            val d = "123456789 0"[n]; c.drawText(d.toString(), x + 84f, y + 66f, digit)
            hints[d - '0']?.let { letter.color = if (on) Color.WHITE else 0xFF969696.toInt(); c.drawText(it, x + 112f, y + 66f, letter) }
        }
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

    private companion object { const val FIELD = 0; const val EYE = 1; const val CANCEL = 2; const val OK = 3; const val HELP = 4
        /** The pad's twelve, and its places. */
        const val ONE = 10; const val BOX = 172f; const val GRID = 242f; const val ROW = 90f; const val CELL = 214f }
}
