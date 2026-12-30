package dev.tenshell.phone

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.provider.CallLog
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import dev.tenshell.hub.Notices
import dev.tenshell.hub.People
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Page
import dev.tenshell.kit.Type
import dev.tenshell.people.Book
import dev.tenshell.people.Cards
import dev.tenshell.people.Hit
import dev.tenshell.people.Typed
import dev.tenshell.people.find
import dev.tenshell.people.written
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** The dial pad: what is typed on top, who has such a number under it, twelve keys, Call. The keyboard types here too. */
class PadPane(context: Context) : Page(context) {
    private val phone get() = host as PhonePage
    private val typed = Typed()
    private val book = Book.of(context)
    private var hits = listOf<Hit>()
    private var chosen = ""
    private var opened = false
        set(on) { if (field == on) return; field = on; drop.go(if (on) 1f else 0f, 200f); if (!on) lit = if (lit >= MATCH) -1 else lit }
    private val drop = Glide { invalidate() }
    private val scroll = Scroll()

    // Places: 0-11 the keys, then these; from MATCH on the people found.
    private var pressed = -1; private var lit = -1; private var held = false
    private val washes = HashMap<Int, Glide>(); private val swells = HashMap<Int, Glide>()

    private val digit = Look.text(78f, Look.regular, 0); private val star = Look.text(107f, Look.regular, 0); private val letters = Look.text(32f, Look.regular, 0); private val plus = Look.text(46f, Look.regular, 0)
    private val small = Look.text(24f, Look.regular, 0); private val number = Look.text(50f, Look.light, 0); private val slant = Look.text(47f, Look.lightItalic, 0); private val call = Look.text(21f, Look.regular, Color.WHITE)
    private val row get() = (88f * Type.k).roundToInt().toFloat()

    private val again: () -> Unit = { look() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); book.changed += again }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); book.changed -= again; tone?.release(); tone = null }

    private fun look() {
        hits = if (typed.empty) emptyList() else find(book.all, typed, People::nice)
        scroll.end = max(0f, minOf(hits.size, 20) * row - (FOOT - BAND)); scroll.to(0f)
        // Letters that are no number can only be a name: who it may be is all there is to see.
        opened = if (typed.name && chosen.isEmpty()) hits.isNotEmpty() else opened && hits.isNotEmpty()
        if (lit >= MATCH) lit = if (hits.isEmpty()) -1 else MATCH
        invalidate()
    }

    fun fill(n: String) { typed.set(n); chosen = ""; look() }
    private fun add(s: String) { chosen = ""; typed.add(s); check(); look() }
    private fun erase() { chosen = ""; typed.back(); look() }
    fun clear() { chosen = ""; typed.clear(); look() }
    /** Codes that act by being written. */
    private fun check() {
        if (typed.number == "*#06#") { clear(); val l = Dial.imei(context); pages.dialog.ask("IMEI", l.joinToString("\n").ifEmpty { "None" }, Act("OK") {}) }
        else if (typed.number.startsWith("*#*#") && typed.number.endsWith("#*#*")) { val n = typed.number; clear(); Dial.call(context, n) }
    }
    private fun choose(h: Hit) { chosen = h.who.name; typed.set(h.number.number); opened = false; lit = -1; look(); opened = false }
    private fun dial() {
        if (typed.name) { hits.firstOrNull()?.let(::choose); return }
        if (typed.number.isNotEmpty()) { Dial.call(context, typed.number); clear(); return }
        // Nothing typed: the last number called, to look at first.
        Desk.work.execute { val n = try { Calls.read(context, 200).firstOrNull { it.type == CallLog.Calls.OUTGOING_TYPE && it.number.isNotEmpty() }?.number } catch (e: Exception) { null }; if (n != null) post { fill(n) } }
    }

    // ---- drawing

    private fun y(n: Int) = KEYS + (n / 3) * KEY

    override fun onDraw(c: Canvas) {
        val bright = colors.bright; val ink = colors.text
        fill.color = colors.surface; c.drawRect(0f, 0f, W, H, fill)
        for (n in 0..11) key(c, n, ink)
        // Call, and back over the last one.
        fill.color = Dial.GREEN; c.drawRect(16f, CALL, 468f, CALL + 85f, fill); wash(c, CALLKEY, 16f, CALL, 468f, CALL + 85f)
        c.save(); val s = swell(CALLKEY); c.scale(s, s, 80f, CALL + 42f)
        Look.icon(c, "phone-fill", 79f, CALL + 39f, 60f, Color.WHITE); c.drawText("Call", 112f, CALL + 66f, call); c.restore()
        wash(c, BACK, 479f, CALL, 709f, CALL + 85f)
        c.save(); val b = swell(BACK); c.scale(b, b, 549f, CALL + 42f); Look.icon(c, "backspace-fill", 549f, CALL + 38f, 48f, 0xFF8F8F8F.toInt(), if (typed.empty) .4f else 1f); c.restore()
        if (drop.at > 0f) people(c)
        band(c, bright, ink)
        if (scroll.step(System.nanoTime())) postInvalidateOnAnimation()
    }

    private fun band(c: Canvas, bright: Boolean, ink: Int) {
        val some = !typed.empty; val quiet = if (bright) 0xFFE6E6E6.toInt() else 0xFF191919.toInt()
        fill.color = colors.surface; c.drawRect(0f, 0f, W, BAR, fill)
        fill.color = quiet; c.drawRect(0f, BAR, W, BAND, fill)
        val end = if (typed.name) W else 632f
        if (some || lit == FIELD) { fill.color = Look.FOCUS; c.drawRect(0f, BAR, end, BAND, fill) }
        val on = some || lit == FIELD
        if (some) {
            small.color = 0xBFFFFFFF.toInt()
            val t = chosen.ifEmpty { if (hits.size > 20) "Over 20 matching numbers found" else if (hits.size == 1) "1 matching number found" else "${hits.size} matching numbers found" }
            c.drawText(Look.short(t, small, end - 110f).toString(), 16f, 68f, small)
        }
        val words = if (typed.name) typed.keyed else if (typed.number.isEmpty()) "Enter Number" else People.nice(typed.number)
        val p = if (some) number else slant
        p.color = if (on) Color.WHITE else if (bright) 0xFF9A9A9A.toInt() else 0xFF5C5C5C.toInt()
        // A long number is smaller, then loses its beginning.
        val room = end - 18f - if (hits.isNotEmpty()) 84f else 18f; p.textSize = if (some) 50f else 47f
        val wide = p.measureText(words); if (wide > room) p.textSize = max(28f, p.textSize * room / wide)
        c.drawText(android.text.TextUtils.ellipsize(words, p, room, android.text.TextUtils.TruncateAt.START).toString(), 18f, 129f, p)
        if (hits.isNotEmpty()) { c.save(); c.rotate(180f * drop.at, end - 42f, 112f); Look.icon(c, "caret-down", end - 42f, 112f, 40f, Color.WHITE); c.restore() }
        if (!typed.name) {
            val l = lit == ADD; if (l) { fill.color = Look.FOCUS; c.drawRect(632f, BAR, W, BAND, fill) }
            Look.icon(c, "user-plus-fill", 676f, 117f, 56f, if (l) Color.WHITE else if (typed.number.isEmpty()) 0xFF6F6F6F.toInt() else ink, if (pressed == ADD) .4f else 1f)
        }
    }

    private fun key(c: Canvas, n: Int, ink: Int) {
        val x = 4f + (n % 3) * 236f; val y = y(n); val d = DIGITS[n]; val mid = y + KEY / 2
        if (lit == n) { fill.color = Look.FOCUS; c.drawRect(x + 7f, y, x + 229f, y + KEY, fill) }
        wash(c, n, x + 7f, y, x + 229f, y + KEY)
        val tint = if (lit == n) Color.WHITE else ink
        c.save(); val s = swell(n); c.scale(s, s, x + 84f, mid)
        val p = if (d == '*') star else digit; p.color = tint
        val at = x + when (d) { '*' -> 53f; '1' -> 55f; '#' -> 52f; else -> 54f }
        val base = if (d == '*') mid + 60f else mid + 29f
        c.drawText(d.toString(), at, base, p); val end = at + p.measureText(d.toString())
        when (d) {
            '1' -> { fill.color = tint; fill.style = Paint.Style.STROKE; fill.strokeWidth = 4f; c.drawCircle(end + 25f, base - 13f, 11.5f, fill); c.drawCircle(end + 56f, base - 13f, 11.5f, fill); fill.style = Paint.Style.FILL; c.drawRect(end + 25f, base - 4f, end + 56f, base, fill) }
            '0' -> { plus.color = tint; c.drawText("+", end + 9f, base + 5f, plus) }
            else -> if (LETTERS[n].isNotEmpty()) { letters.color = tint; c.drawText(LETTERS[n], end + 12f, base - 5f, letters) }
        }
        c.restore()
    }

    /** Who it may be, come down over the keys. */
    private fun people(c: Canvas) {
        val tall = FOOT - BAND
        c.save(); c.clipRect(0f, BAND, W, BAND + tall * drop.at); fill.color = colors.surface; c.drawRect(0f, BAND, W, FOOT, fill)
        for ((n, h) in hits.take(20).withIndex()) {
            val y = BAND + n * row - scroll.at; if (y > FOOT || y + row < BAND) continue
            val on = lit == MATCH + n; val k = Type.k; val size = row - 2f
            if (on) { fill.color = Look.FOCUS; c.drawRect(0f, y, W, y + size, fill) } else if (pressed == MATCH + n && SystemClock.uptimeMillis() - at0 > 100) { fill.color = if (colors.bright) 0x1A000000 else 0x26FFFFFF; c.drawRect(0f, y, W, y + size, fill) }
            fill.color = colors.rule; c.drawRect(0f, y + size, W, y + row, fill)
            val f = book.face(h.who) { invalidate() }
            if (f != null) Type.face(c, f, 0f, y, size) else Type.figure(c, 0f, y, size, colors.bright)
            Type.name.typeface = Look.regular; Type.name.color = if (on) Color.WHITE else colors.text; Type.text.color = if (on) 0xD0FFFFFF.toInt() else colors.second
            written(c, Look.short(h.who.name, Type.name, W - size - 32f), size + 16f, y + 39f * k, Type.name, h.inName, on)
            val kind = if (h.number.kind.isEmpty()) "" else h.number.kind + ": "; c.drawText(kind, size + 16f, y + 74f * k, Type.text)
            written(c, People.nice(h.number.number), size + 16f + Type.text.measureText(kind), y + 74f * k, Type.text, h.inNumber, on)
        }
        c.restore()
    }

    private fun wash(c: Canvas, n: Int, x: Float, y: Float, x1: Float, y1: Float) { val a = washes[n]?.at ?: 0f; if (a > 0f) { fill.color = Look.fade(0xFFACACAC.toInt(), .5f * a); c.drawRect(x, y, x1, y1, fill) } }
    private fun swell(n: Int) = 1f + .15f * (swells[n]?.at ?: 0f)
    private fun down(n: Int) { if (n in 0..BACK) { washes.getOrPut(n) { Glide { invalidate() } }.go(1f, 150f, ease = Glide::outQuart); swells.getOrPut(n) { Glide { invalidate() } }.go(1f, 300f) }; invalidate() }
    private fun up(n: Int) { washes[n]?.go(0f, 333f, wait = 50, ease = { it * it * it }); swells[n]?.go(0f, 300f); invalidate() }

    // ---- the finger

    private var at0 = 0L; private var y0 = 0f; private var last = 0f; private var moved = false
    private val speed = android.view.VelocityTracker.obtain()
    private val hold = Runnable { holding() }
    private fun placeOf(x: Float, y: Float): Int = when {
        y < BAR -> -1
        y < BAND -> if (x > 632f && !typed.name) ADD else FIELD
        y >= FOOT -> -1
        opened -> ((y - BAND + scroll.at) / row).toInt().let { if (it < minOf(hits.size, 20)) MATCH + it else SHADE }
        y >= CALL - 4f -> if (x < 474f) CALLKEY else BACK
        y >= KEYS -> ((y - KEYS) / KEY).toInt().coerceAtMost(3) * 3 + (x / 240f).toInt().coerceAtMost(2)
        else -> -1
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                speed.clear(); speed.addMovement(e); at0 = SystemClock.uptimeMillis(); y0 = e.y; last = e.y; moved = false; held = false; lit = -1; scroll.grab()
                pressed = placeOf(e.x, e.y); down(pressed); sound(pressed)
                // A digit is there as the key goes down.
                if (pressed in 0..11) add(DIGITS[pressed].toString()) else if (pressed == BACK) erase()
                postDelayed(hold, 500)
            }
            MotionEvent.ACTION_MOVE -> {
                speed.addMovement(e)
                if (opened && pressed >= SHADE && (moved || abs(e.y - y0) > 12f)) { if (!moved) { moved = true; removeCallbacks(hold); pressed = SHADE; last = y0 }; scroll.drag(e.y - last); last = e.y; invalidate() }
                else if (pressed >= 0 && placeOf(e.x, e.y) != pressed) { removeCallbacks(hold); up(pressed); pressed = -1 }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold); val n = pressed; pressed = -1; up(n)
                if (moved) { speed.computeCurrentVelocity(1000); scroll.release(-speed.yVelocity, System.nanoTime()); invalidate() }
                else if (e.actionMasked == MotionEvent.ACTION_UP && !held && n > BACK - 1) click(n)
                else if (e.actionMasked == MotionEvent.ACTION_UP && !held && n == CALLKEY) dial()
            }
        }
        return true
    }
    private fun click(n: Int) { when {
        n == CALLKEY -> dial(); n == FIELD -> if (hits.isNotEmpty()) opened = !opened
        n == ADD -> if (typed.number.isNotEmpty()) Cards.add(pages, typed.number)
        n == SHADE -> opened = false; n >= MATCH -> hits.getOrNull(n - MATCH)?.let(::choose)
    } }
    private fun holding() {
        held = true
        when (val n = pressed) {
            0 -> if (typed.number == "1") { clear(); Dial.voicemail(context) }
            in 1..8 -> if (typed.number.length == 1) phone.speed(n + 1)?.let { clear(); if (it == Speed.VOICEMAIL) Dial.voicemail(context) else Dial.call(context, it) }
            9 -> { erase(); add("p") }; 10 -> { erase(); add("+") }; 11 -> { erase(); add("w") }
            BACK -> clear()
            FIELD -> pages.menu.hold(dev.tenshell.kit.Held(if (typed.empty) "Dial Pad" else People.nice(typed.number), "", acts()), emptyList())
            else -> { held = false; return }
        }
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
    }
    private var tone: ToneGenerator? = null
    private fun sound(n: Int) {
        if (n !in 0..11 || Settings.System.getInt(context.contentResolver, Settings.System.DTMF_TONE_WHEN_DIALING, 1) == 0 || context.getSystemService(AudioManager::class.java).ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        try { (tone ?: ToneGenerator(AudioManager.STREAM_DTMF, 80).also { tone = it }).startTone(TONES[n], 120) } catch (e: RuntimeException) {}
    }

    // ---- keys and trackpad

    private fun paste() = context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().filter { it in "0123456789+*#" }
    override fun acts(): List<Act> {
        val p = paste()
        return listOf(Act("Paste", "note", on = p.isNotEmpty()) { add(p) }, Act("Copy", "copy", on = typed.number.isNotEmpty()) { Notices.copy(context, typed.number); pages.toast.say("Copied") },
            Act("Add Pause", "pause", on = typed.number.isNotEmpty()) { add("p") }, Act("Add Wait", "timer", on = typed.number.isNotEmpty()) { add("w") },
            Act("Send Text Message", "chat-circle-text", on = typed.number.isNotEmpty()) { Dial.text(context, typed.number) }, Act("Add to Contact", "contact-add", on = typed.number.isNotEmpty()) { Cards.add(pages, typed.number) })
    }
    override fun back(): Boolean { if (opened && !typed.name) opened = false else if (!typed.empty) clear() else return false; return true }

    /** A key of the keyboard: a digit, or a letter that has one printed on it, or only a letter. */
    fun takes(e: KeyEvent) = !e.isCtrlPressed && (e.getUnicodeChar(0).toChar().isLetter() || e.unicodeChar.toChar().let { !it.isLetter() && it in "0123456789*#+" })
    fun typed(e: KeyEvent): Boolean {
        if (!takes(e)) return false
        val plain = e.getUnicodeChar(0).toChar(); val alt = e.getUnicodeChar(KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON).toChar(); val now = e.unicodeChar.toChar()
        val dials = { x: Char -> x.takeIf { it in "0123456789*#+" } }
        when {
            dials(now) != null && !now.isLetter() -> { chosen = ""; typed.key(now, now) }
            plain.isLetter() -> { chosen = ""; typed.key(plain, dials(alt)) }
            else -> return false
        }
        check(); look(); return true
    }

    override fun key(code: Int, e: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DEL -> { if (typed.empty) return false; erase(); return true }
            KeyEvent.KEYCODE_ENTER -> { if (lit >= 0) { if (e.repeatCount == 0) press(lit) } else if (e.repeatCount == 0) dial(); return true }
            KeyEvent.KEYCODE_DPAD_CENTER -> { if (e.repeatCount == 0 && lit >= 0) press(lit) else if (e.repeatCount == 0 && foot.lit >= 0) foot.click(); return true }
            KeyEvent.KEYCODE_CALL -> { if (e.repeatCount == 0) dial(); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { step(code); return true }
        }
        return e.repeatCount == 0 && typed(e)
    }
    private fun press(n: Int) { when (n) { in 0..11 -> { down(n); sound(n); add(DIGITS[n].toString()); postDelayed({ up(n) }, 100) }; BACK -> { down(n); erase(); postDelayed({ up(n) }, 100) }; else -> click(n) } }

    private fun step(code: Int) {
        val left = code == KeyEvent.KEYCODE_DPAD_LEFT; val right = code == KeyEvent.KEYCODE_DPAD_RIGHT; val down = code == KeyEvent.KEYCODE_DPAD_DOWN
        if (foot.lit >= 0) { if (left) foot.step(-1) else if (right) foot.step(1) else if (!down) { foot.light(-1); lit = CALLKEY }; invalidate(); return }
        val n = lit
        lit = when {
            opened -> { val m = n - MATCH; when { n < MATCH -> if (down) MATCH else n; down -> MATCH + minOf(minOf(hits.size, 20) - 1, m + 1); left || right -> n; m > 0 -> n - 1; else -> FIELD } }
            // From the field down one is among who was found.
            n < 0 -> if (hits.isNotEmpty() && down) { opened = true; MATCH } else if (down) 0 else if (left || right) 4 else FIELD
            n in 0..11 -> if (left) if (n % 3 > 0) n - 1 else n else if (right) if (n % 3 < 2) n + 1 else n else if (down) if (n < 9) n + 3 else if (n == 11) BACK else CALLKEY else if (n > 2) n - 3 else if (n == 2 && !typed.name) ADD else FIELD
            n == CALLKEY -> if (right) BACK else if (down) { foot.enter(); -1 } else if (left) n else 9
            n == BACK -> if (left) CALLKEY else if (down) { foot.enter(); -1 } else if (right) n else 11
            n == FIELD -> if (right && !typed.name) ADD else if (down) if (hits.isNotEmpty()) { opened = true; MATCH } else 0 else n
            n == ADD -> if (left) FIELD else if (down) 2 else n
            else -> -1
        }
        if (lit >= MATCH) { val y = (lit - MATCH) * row; val view = FOOT - BAND; if (y < scroll.at) scroll.to(y) else if (y + row > scroll.at + view) scroll.to(y + row - view) }
        invalidate()
    }
    override fun left() { removeCallbacks(hold); pressed = -1; lit = -1 }

    companion object {
        const val BAND = 153f; const val KEYS = 172f; const val KEY = 86f; const val CALL = 522f
        const val CALLKEY = 12; const val BACK = 13; const val FIELD = 14; const val ADD = 15; const val SHADE = 16; const val MATCH = 20
        const val DIGITS = "123456789*0#"
        val LETTERS = listOf("", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ", "", "", "")
        val TONES = intArrayOf(ToneGenerator.TONE_DTMF_1, ToneGenerator.TONE_DTMF_2, ToneGenerator.TONE_DTMF_3, ToneGenerator.TONE_DTMF_4, ToneGenerator.TONE_DTMF_5, ToneGenerator.TONE_DTMF_6, ToneGenerator.TONE_DTMF_7, ToneGenerator.TONE_DTMF_8, ToneGenerator.TONE_DTMF_9, ToneGenerator.TONE_DTMF_S, ToneGenerator.TONE_DTMF_0, ToneGenerator.TONE_DTMF_P)
    }
}
