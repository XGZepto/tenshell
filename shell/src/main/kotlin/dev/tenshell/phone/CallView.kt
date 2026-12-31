package dev.tenshell.phone

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.telecom.Call
import android.telecom.CallAudioState
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import dev.tenshell.hub.SmsTalk
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Type
import dev.tenshell.people.Person
import dev.tenshell.ui.Look
import dev.tenshell.ui.early
import kotlin.math.abs

/**
 * BlackBerry 10's call screen. Ringing shows a full screen caller picture, the name at the bottom,
 * buttons for Answer, Silence, Reply and Reject, and pulsing bars above the Call and End keys.
 * During a call it shows the same picture with buttons below.
 */
class CallView(private val a: CallActivity) : View(a) {
    private enum class Kind { EASY, PLATE, ROW, KEY }
    private class Zone(val id: String, val r: RectF, val kind: Kind, val text: String = "", val icon: String = "", val on: Boolean = false, val able: Boolean = true, val fill: Int = 0, val run: () -> Unit = {})
    private class Choice(val text: String, val icon: String? = null, val on: Boolean = false, val run: () -> Unit)
    private class Choices(val id: String, val title: String, val rows: List<Choice>)

    private var zones = listOf<Zone>(); private var lit: String? = null; private var pressed: Zone? = null
    private var list: String? = null; private var pad = false; private var tones = ""
    private var rung: Call? = null; private var born = 0L
    private var photo: Bitmap? = null; private var photoOf: Long = -1
    private val washes = HashMap<String, Glide>()
    private val tray = Glide(1f) { invalidate() }

    // ---- State

    fun look() {
        val r = Lines.ringing
        if (r !== rung) { if (rung != null && r == null && Lines.front != null) { tray.set(0f); tray.go(1f, 500f, ease = { it * it }) }; rung = r; born = System.nanoTime(); list = null; lit = null }
        if (Lines.front == null) { pad = false; tones = "" }
        val p = who()?.person
        if (p?.id != photoOf.takeIf { it >= 0 }) { photo = null; photoOf = p?.id ?: -1; if (p?.picture != null) load(p) }
        lay()
    }
    private fun load(p: Person) = Desk.work.execute { val b = Lines.picture(context, p); post { if (photoOf == p.id) { photo = b; invalidate() } } }
    private fun who() = (rung ?: Lines.front)?.let(Lines::who) ?: Lines.last?.who

    private fun choices(): Choices? {
        val r = rung
        if (r != null) return when (list) {
            "reply" -> Choices("reply", "Reply Now with a message:", listOf("I'm busy and I can't take your call.", "I'll return your call shortly.", "I'm on my way.").map { t -> Choice(t) { reply(r, t) } } +
                if (a.locked) emptyList() else listOf(Choice("Custom message...") { reply(r, null) }))
            "waiting" -> Choices("waiting", "Accepting this call will...", listOf(Choice("Hold current call", "pause", !Lines.ends) { Lines.ends = false; lay() }, Choice("End current call", "phone-x", Lines.ends) { Lines.ends = true; lay() }))
            else -> null
        }
        Lines.waits?.let { (_, rest) -> return Choices("waits", "Dial or Skip Extension", listOf(Choice("Dial $rest", "keypad") { Lines.goOn(true) }, Choice("Skip", "skip-forward") { Lines.goOn(false) })) }
        if (Lines.choosing != null) return Choices("sim", "Call with", Lines.accounts().map { (h, name) -> Choice(name, "phone") { Lines.with(h) } } + Choice("Cancel", "x") { Lines.end() })
        return when (list) {
            "audio" -> Choices("audio", "Audio", listOfNotNull(route(CallAudioState.ROUTE_EARPIECE, "Handset", "phone"), route(CallAudioState.ROUTE_SPEAKER, "Speaker", "speaker-high"), route(CallAudioState.ROUTE_WIRED_HEADSET, "Headset", "headphones"), route(CallAudioState.ROUTE_BLUETOOTH, bluetooth(), "bluetooth")))
            "members" -> Lines.members(Lines.front).takeIf { it.isNotEmpty() }?.let { l -> Choices("members", "Conference Call", l.map { c -> Choice(Lines.who(c).title, "phone-x") { c.disconnect() } }) }
            else -> null
        }
    }
    private fun bluetooth() = try { Lines.audio?.activeBluetoothDevice?.name ?: Lines.audio?.supportedBluetoothDevices?.firstOrNull()?.name } catch (e: SecurityException) { null } ?: "Bluetooth"
    private fun route(r: Int, name: String, icon: String) = if (Lines.routes and r == 0) null else Choice(name, icon, Lines.route == r) { list = null; Lines.through(r); lay() }

    private fun reply(c: Call, text: String?) {
        val n = c.details.handle?.schemeSpecificPart.orEmpty(); Lines.decline()
        if (text == null) a.write(n) else { val app = a.applicationContext; Desk.work.execute { try { SmsTalk.to(app, listOf(n)).send(text)?.let { android.util.Log.w("TenShellCall", "reply: $it") } } catch (e: Exception) { android.util.Log.w("TenShellCall", "reply", e) } } }
    }

    /** Lays out every button. */
    private fun lay() {
        val out = ArrayList<Zone>(); val ch = choices(); val r = rung
        if (ch != null) {
            val foot = if (r != null) 580f else 720f; val top = foot - 80f * ch.rows.size
            ch.rows.forEachIndexed { i, c -> out += Zone("${ch.id}$i", RectF(0f, top + 80f * i, W, top + 80f * (i + 1)), Kind.ROW, c.text, c.icon ?: "", c.on, run = c.run) }
        }
        if (r != null) {
            fun plate(id: String, n: Int, icon: String, on: Boolean = false, able: Boolean = true, fill: Int = 0xCC000000.toInt(), run: () -> Unit) { val x = 68f + n * (584f - 86f) / 3; out += Zone(id, RectF(x, 598f, x + 86f, 684f), Kind.PLATE, "", icon, on, able, fill, run) }
            val number = r.details.handle?.schemeSpecificPart.orEmpty()
            plate("answer", 0, "phone", fill = Dial.GREEN) { Lines.answer() }
            if (Lines.front == null) plate("silence", 1, "bell-slash", able = !Lines.silent) { Lines.quiet() }
            else plate("waiting", 1, if (list == "waiting") "caret-down" else if (Lines.ends) "phone-x" else "pause", list == "waiting") { list = if (list == "waiting") null else "waiting"; lay() }
            if (number.isNotEmpty() && Lines.who(r).name != "Private Number") plate("reply", 2, if (list == "reply") "caret-down" else "chat-circle-text", list == "reply") { list = if (list == "reply") null else "reply"; lay() }
            plate("reject", 3, "phone-x", fill = Dial.RED) { Lines.decline() }
        } else if (ch == null) {
            val on = Lines.front != null && !Lines.ending; val up = Lines.talking || Lines.held; val two = Lines.other
            val loud = Lines.route == CallAudioState.ROUTE_SPEAKER; val blue = Lines.routes and CallAudioState.ROUTE_BLUETOOTH != 0
            val speaker: () -> Unit = { if (blue) { list = "audio"; lay() } else Lines.through(if (loud) CallAudioState.ROUTE_WIRED_OR_EARPIECE else CallAudioState.ROUTE_SPEAKER) }
            val ears = if (Lines.route == CallAudioState.ROUTE_BLUETOOTH) "bluetooth" else "speaker-high"; val named = if (blue) "Audio" else "Speaker"
            fun easy(id: String, x: Float, y: Float, w: Float, text: String, icon: String, lit: Boolean = false, able: Boolean = on, fill: Int = 0, run: () -> Unit) { out += Zone(id, RectF(x, y, x + w, y + 120f), Kind.EASY, text, icon, lit, able, fill, run) }
            if (pad) {
                for (n in 0..11) { val x = (n % 3) * 240f; val y = 240f + (n / 3) * 84f; out += Zone("key$n", RectF(x, y, x + 240f, y + 84f), Kind.KEY, PadPane.DIGITS[n].toString()) }
                easy("end", 24f, 576f, 224f, "End Call", "phone-x", fill = Dial.RED) { Lines.end() }
                easy("speaker", 248f, 576f, 224f, named, ears, loud, run = speaker)
                easy("hide", 472f, 576f, 224f, "Hide", "caret-down") { pad = false; lit = "pad"; lay() }
            } else {
                easy("speaker", 24f, 320f, 224f, named, ears, loud, run = speaker)
                easy("mute", 248f, 320f, 224f, if (Lines.muted) "Unmute" else "Mute", "microphone-slash", Lines.muted) { Lines.mute(!Lines.muted) }
                easy("pad", 472f, 320f, 224f, "Dial Pad", "keypad") { pad = true; if (lit != null) lit = "key0"; lay() }
                val swaps = two != null && Lines.held != (two.details.state == Call.STATE_HOLDING)
                easy("hold", 24f, 448f, 336f, if (swaps) "Swap Calls" else if (Lines.held) "Resume" else "Hold", if (swaps) "swap" else if (Lines.held) "play" else "pause", !swaps && Lines.held, on && up && (swaps || Lines.can(Lines.front, Call.Details.CAPABILITY_HOLD))) { Lines.hold() }
                if (two != null || Lines.merges) easy("merge", 360f, 448f, 336f, "Merge Calls", "arrows-merge", able = on && Lines.merges) { Lines.merge() } else easy("add", 360f, 448f, 336f, "Add a Call", "plus", able = on && up) { a.more() }
                easy("end", 24f, 576f, 672f, "End Call", "phone-x", fill = Dial.RED) { Lines.end() }
            }
        }
        zones = out
        if (lit != null && zones.none { it.id == lit }) lit = zones.firstOrNull { it.able }?.id
        contentDescription = listOf(headline(), sub()).filter { it.isNotEmpty() }.joinToString(", "); invalidate()
    }

    private fun headline(): String {
        if (Lines.front == null) return Lines.last?.text ?: ""
        return if (Lines.ending) "Call Ended" else if (Lines.held) "Call Held" else if (!Lines.talking) "Calling" else if (Lines.muted) "Call Muted" else who()?.title.orEmpty()
    }
    private fun sub(): String { val w = who() ?: return ""; val h = headline(); return if (h != w.title) w.title else if (w.name.isNotEmpty()) w.nice.ifEmpty { w.kind } else "" }

    // ---- Touch and keys

    private fun wash(id: String, down: Boolean) = washes.getOrPut(id) { Glide { invalidate() } }.let { if (down) it.go(1f, 150f, ease = { t -> 1 - (1 - t).let { r -> r * r * r * r * r } }) else it.go(0f, 333f, 50, { t -> t * t * t }) }
    private fun press(z: Zone) { pressed = z; wash(z.id, true); if (z.kind == Kind.KEY) tone(z.text[0]); invalidate() }
    private fun let(run: Boolean) { val z = pressed ?: return; pressed = null; wash(z.id, false); if (z.kind == Kind.KEY) Lines.hush() else if (run && z.able) z.run(); invalidate() }
    private fun tone(c: Char) { tones += c; Lines.tone(c) }
    /** Releases any pressed button when the screen is left. */
    fun still() { let(false) }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lit = null; val z = zones.firstOrNull { it.r.contains(e.x, e.y) && it.able }; if (z != null) press(z) else if (rung == null && !pad && list == null && e.y in 136f..296f && Lines.members(Lines.front).isNotEmpty()) { list = "members"; lay() } else if (choices() != null) { list = null; lay() }; invalidate() }
            MotionEvent.ACTION_MOVE -> pressed?.let { if (!RectF(it.r).apply { inset(-24f, -24f) }.contains(e.x, e.y)) let(false) }
            MotionEvent.ACTION_UP -> let(true)
            MotionEvent.ACTION_CANCEL -> let(false)
        }
        return true
    }

    fun back(): Boolean { if (list != null) { list = null; lay(); return true }; if (pad) { pad = false; lay(); return true }; return false }

    private val held = HashMap<Int, Char>()
    fun key(code: Int, e: KeyEvent): Boolean {
        val down = e.action == KeyEvent.ACTION_DOWN
        if (!down) held.remove(code)?.let { Lines.hush(); return true }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) step(code); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                val z = zones.firstOrNull { it.id == lit }
                if (z == null) { if (down) { lit = first(); invalidate() } } else if (down && e.repeatCount == 0 && z.able) press(z) else if (!down) let(true)
                return true
            }
            // With two calls the Call key swaps them. With one it holds or resumes.
            KeyEvent.KEYCODE_CALL -> { if (down && e.repeatCount == 0) { if (rung != null) Lines.answer() else if (Lines.talking || Lines.held) Lines.hold() }; return true }
        }
        if (rung != null || Lines.front == null || e.isCtrlPressed || code == KeyEvent.KEYCODE_BACK) return false
        val c = e.getUnicodeChar(0).toChar(); val alt = e.getUnicodeChar(KeyEvent.META_ALT_ON).toChar(); val with = e.unicodeChar.toChar()
        val digit = sequenceOf(with, alt, c).firstOrNull { it in "0123456789*#" }
        if (digit != null) { if (down && e.repeatCount == 0) { if (!pad) { pad = true; lay() }; held[code] = digit; tone(digit); val n = PadPane.DIGITS.indexOf(digit); wash("key$n", true); postDelayed({ wash("key$n", false) }, 120); invalidate() }; return true }
        if (!down || e.repeatCount > 0) return c.code != 0
        when { c == '$' || alt == '$' || with == '$' -> zones.firstOrNull { it.id == "speaker" }?.run?.invoke(); c == 'h' -> if (Lines.talking || Lines.held) Lines.hold(); c == 'm' -> Lines.mute(!Lines.muted); else -> return false }
        return true
    }
    private fun first() = (zones.firstOrNull { it.kind == Kind.ROW } ?: zones.firstOrNull { it.able })?.id
    private fun step(code: Int) {
        val z = zones.firstOrNull { it.id == lit }; if (z == null) { lit = first(); invalidate(); return }
        val x = z.r.centerX(); val y = z.r.centerY()
        val dx = if (code == KeyEvent.KEYCODE_DPAD_LEFT) -1 else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else 0; val dy = if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else if (code == KeyEvent.KEYCODE_DPAD_DOWN) 1 else 0
        zones.filter { it !== z && it.able }.mapNotNull { t ->
            val ax = t.r.centerX() - x; val ay = t.r.centerY() - y; val on = ax * dx + ay * dy; val off = abs(ax * dy) + abs(ay * dx)
            if (on < 20f || dx != 0 && off > 50f) null else t to on * 4 + off
        }.minByOrNull { it.second }?.let { lit = it.first.id; invalidate() }
    }

    // ---- Drawing

    override fun onDraw(c: Canvas) {
        val bright = Look.colors(context).bright; backdrop(c); if (rung == null) talking(c, bright)
        choices()?.let { ch ->
            val top = zones.first { it.kind == Kind.ROW }.r.top - 80f
            if (rung == null) { fill.color = 0xF0141414.toInt(); c.drawRect(0f, top, W, H, fill) } else { fill.color = 0x40000000; c.drawRect(0f, 0f, W, 580f, fill) }
            fill.color = 0x4D000000; c.drawRect(0f, top, W, top + 80f, fill); fill.color = 0xFF0092CC.toInt(); c.drawRect(0f, top + 76f, W, top + 80f, fill)
            c.drawText(ch.title, 24f, top + 48f, line)
        }
        for (z in zones) if (rung != null || tray.at >= 1f) zone(c, z, bright)
        if (rung != null) { name(c); bars(c); postInvalidateOnAnimation() }
    }

    private fun backdrop(c: Canvas) {
        val p = photo
        if (p != null) { val s = maxOf(W / p.width, H / p.height); dst.set((W - p.width * s) / 2, (H - p.height * s) / 2, (W + p.width * s) / 2, (H + p.height * s) / 2); c.drawBitmap(p, null, dst, pic) }
        else {
            c.drawRect(0f, 0f, W, H, ground); c.save(); c.translate(136f, 40f); c.scale(446f, 446f); fill.color = 0xFF2D2D2D.toInt(); c.drawPath(figure, fill); c.restore(); c.drawRect(136f + 446f * .06f, 40f + 446f * .93f, 136f + 446f * .94f, H, fill)
        }
        // Shading so the name is readable over any picture.
        val foot = if (rung != null) H else info() + 160f
        c.save(); c.translate(0f, foot - 400f); c.drawRect(0f, 0f, W, 400f, shade); c.restore()
        if (rung == null && Lines.held) {
            fill.color = 0x99000000.toInt(); c.drawRect(0f, 0f, W, H, fill)
            if (!pad) { fill.color = 0x4D000000; c.drawRect(308f, 42f, 412f, 146f, fill); fill.color = Color.WHITE; c.drawRect(339f, 68f, 353f, 120f, fill); c.drawRect(367f, 68f, 381f, 120f, fill) }
        }
    }
    /** The top of the caller's name and number. */
    private fun info() = if (pad) -16f else 136f

    private fun talking(c: Canvas, bright: Boolean) {
        val y = info(); val h = headline(); val s = if (pad) "" else sub(); val two = Lines.other
        if (two != null && !pad) { fill.color = 0x99000000.toInt(); c.drawRect(0f, y - 52f, W, y, fill); val w = Lines.who(two).title; c.drawText(Look.short(if (!Lines.held && two.details.state == Call.STATE_ACTIVE) "Joined with $w" else "$w on hold", band, 686f).toString(), 17f, y - 16f, band) }
        val t0 = Lines.since; val gone = if (Lines.front == null) Lines.last?.length ?: -1 else if (t0 > 0) (System.currentTimeMillis() - t0) / 1000 else -1
        val time = if (gone >= 0) Lines.time(gone) else ""
        clock.textAlign = Paint.Align.RIGHT; if (time.isNotEmpty()) c.drawText(time, 705f, y + 92f, clock)
        val room = 688f - if (time.isEmpty()) 0f else clock.measureText(time) + 15f
        val mid = y + 80f
        c.drawText(Look.short(h, name, room).toString(), 17f, if (s.isEmpty()) mid + 18f else mid - 2f, name); if (s.isNotEmpty()) c.drawText(Look.short(s, number, room).toString(), 17f, mid + 40f, number)
        if (t0 > 0 && Lines.front != null) postInvalidateDelayed(1000 - (System.currentTimeMillis() - t0) % 1000)
        // The button area.
        val top = if (pad) 144f else 296f
        fill.color = if (bright) Color.WHITE else Color.BLACK; c.drawRect(0f, top, W, H, fill)
        if (pad) { fill.color = if (bright) 0xFFE6E6E6.toInt() else 0xFF262626.toInt(); c.drawRect(0f, top, W, top + 96f, fill); typed.color = Look.colors(context).text; c.drawText(android.text.TextUtils.ellipsize(tones, typed, 672f, android.text.TextUtils.TruncateAt.START).toString(), 24f, top + 66f, typed) }
        if (tray.at < 1f) { c.saveLayerAlpha(0f, top, W, H, (tray.at * 255).toInt()); for (z in zones) zone(c, z, bright); c.restore() }
    }

    private fun name(c: Canvas) {
        val w = who() ?: return; val open = list != null; val lines = wrap(w.title, if (open) 1 else 2)
        val detail = list != "reply"; val foot = if (open) 40f + 66f * lines.size + 34f else 585f
        var y = if (open) 92f else foot - 34f - 66f * lines.size + 50f
        for (l in lines) { c.drawText(l, 24f, y, big); y += 66f }
        if (detail) {
            val number = listOf(w.nice, w.kind).filter { it.isNotEmpty() }.joinToString(", "); val base = y - 66f + 42f
            // The number and "Incoming Call" alternate every three seconds.
            val ms = (System.nanoTime() - born) / 1_000_000 % 7200; fun quint(t: Float) = t * t * t * t * t
            val k = if (w.name.isEmpty() || number.isEmpty()) 1f else if (ms < 3000) 0f else if (ms < 3600) quint((ms - 3000) / 600f) else if (ms < 6600) 1f else 1 - quint((ms - 6600) / 600f)
            line.alpha = ((1 - k) * 255).toInt(); c.drawText(Look.short(number, line, 672f).toString(), 24f, base + 5f * k, line)
            line.alpha = (k * 255).toInt(); c.drawText("Incoming Call", 24f, base - 5f * (1 - k), line); line.alpha = 255
        }
        if (Lines.front != null && !open) { fill.color = 0x66000000; c.drawRect(0f, 40f, W, 90f, fill); c.drawText(if (Lines.ends) "Accepting this call will end your current call." else "Accepting this call will place your current call on hold.", 24f, 73f, hint) }
    }
    private fun wrap(s: String, most: Int): List<String> {
        if (big.measureText(s) <= 672f || most == 1) return listOf(Look.short(s, big, 672f).toString())
        val n = big.breakText(s, true, 672f, null); val cut = s.lastIndexOf(' ', n).takeIf { it > 0 } ?: n
        return listOf(s.substring(0, cut), Look.short(s.substring(cut).trim(), big, 672f).toString())
    }

    /** Animated bars above the Call and End keys that rise and fade. */
    private fun bars(c: Canvas) {
        val ms = (System.nanoTime() - born) / 1_000_000 % 3000; fun ease(t: Float) = (1 - t.coerceIn(0f, 1f)).let { 1 - it * it * it }
        val out = if (ms > 2000) ease((ms - 2000) / 1000f) else 0f; val rise = if (ms < 2000) ease(ms / 500f) else 1 - out; val see = if (ms < 500) 0f else if (ms < 2000) ease((ms - 500) / 1000f) else 1 - out
        val y = 716f + 4f * (1 - rise)
        fill.color = Look.fade(Dial.GREEN, see); c.drawRect(0f, y, 84f, H, fill); fill.color = Look.fade(Dial.RED, see); c.drawRect(636f, y, W, H, fill)
    }

    private fun zone(c: Canvas, z: Zone, bright: Boolean) {
        val r = z.r; val f = z.id == lit; val dim = if (z.able) 1f else .4f; val w = washes[z.id]?.at ?: 0f; val ink = if (bright) 0xFF262626.toInt() else 0xFFFAFAFA.toInt()
        when (z.kind) {
            Kind.PLATE -> {
                val on = z.on || pressed === z || f
                fill.color = if (on) 0xFF0089BF.toInt() else z.fill; fill.alpha = (fill.alpha * dim).toInt(); c.drawRect(r, fill)
                edge.color = if (f) Color.WHITE else 0x29FFFFFF; edge.strokeWidth = 3f; if (!on || f) c.drawRect(r.left + 1.5f, r.top + 1.5f, r.right - 1.5f, r.bottom - 1.5f, edge)
                Look.icon(c, z.icon + "-fill", r.centerX(), r.centerY(), 64f, Color.WHITE, dim)
            }
            Kind.EASY -> {
                val solid = z.fill != 0; c.save(); c.clipRect(r.left + 4f, r.top + 4f, r.right - 4f, r.bottom - 4f)
                if (solid) c.drawColor(Look.fade(z.fill, dim)); if (f) c.drawColor(if (solid) Look.mix(z.fill, Color.WHITE, .25f) else Look.FOCUS)
                c.drawColor(Look.fade(0xFFACACAC.toInt(), .5f * maxOf(w, if (z.on) 1f else 0f))); c.restore()
                val tint = if (solid || f) Color.WHITE else ink
                Look.icon(c, z.icon + "-fill", r.centerX(), r.top + 47f, 64f, tint, dim); label.color = Look.fade(tint, dim); c.drawText(z.text, r.centerX(), r.top + 99f, label)
            }
            Kind.KEY -> {
                c.save(); c.clipRect(r.left + 7f, r.top, r.right - 7f, r.bottom); if (f) c.drawColor(Look.FOCUS); c.drawColor(Look.fade(0xFFACACAC.toInt(), .5f * w)); c.restore()
                val tint = if (f) Color.WHITE else ink; digit.color = tint; small.color = tint; val y = r.centerY() + if (z.text == "*") 32f else 20f; c.drawText(z.text, r.left + 58f, y, digit)
                val l = PadPane.LETTERS[PadPane.DIGITS.indexOf(z.text[0])]; if (l.isNotEmpty()) c.drawText(l, r.left + 58f + digit.measureText(z.text) + 10f, r.centerY() + 20f, small)
            }
            Kind.ROW -> {
                fill.color = if (pressed === z || f) 0xFF0089BF.toInt() else if (z.on) 0x59000000 else 0x4D141414; c.drawRect(r, fill)
                if (z.icon.isNotEmpty()) Look.icon(c, z.icon, 48f, r.centerY(), 48f, Color.WHITE)
                c.drawText(Look.short(z.text, line, 560f).toString(), if (z.icon.isEmpty()) 24f else 88f, r.centerY() + 9f, line)
                if (z.on) Look.icon(c, "check", 676f, r.centerY(), 40f, Color.WHITE); fill.color = 0x26FFFFFF; c.drawRect(0f, r.bottom - 2f, W, r.bottom, fill)
            }
        }
    }

    init { isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false }

    private companion object {
        const val W = 720f; const val H = 720f
        val fill = Paint(Paint.ANTI_ALIAS_FLAG); val edge = Paint().apply { style = Paint.Style.STROKE }; val pic = Paint(Paint.FILTER_BITMAP_FLAG); val dst = RectF()
        val ground = Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, 0f, 0f, H, 0xFF202020.toInt(), 0xFF101010.toInt(), Shader.TileMode.CLAMP) }
        val shade = Paint(Paint.DITHER_FLAG).apply { shader = LinearGradient(0f, 0f, 0f, 400f, intArrayOf(0, 0x26000000, 0x63000000, 0xCC000000.toInt()), floatArrayOf(0f, .25f, .5f, 1f), Shader.TileMode.CLAMP) }
        val figure: Path = Type.someone
        val name = Look.text(50f, Look.regular, 0xFFFAFAFA.toInt()); val number = Look.text(34f, Look.light, 0xFFFAFAFA.toInt()); val clock = Look.text(34f, Look.light, 0xFFFAFAFA.toInt()).apply { fontFeatureSettings = "tnum" }
        val band = Look.text(28f, Look.regular, 0xFFFAFAFA.toInt()); val typed = Look.text(50f, Look.light, 0); val digit = Look.text(56f, Look.regular, 0); val small = Look.text(22f, Look.regular, 0)
        val label = Look.text(22f, Look.regular, 0, Paint.Align.CENTER); val big = Look.text(59f, Look.light, Color.WHITE); val line = Look.text(27f, Look.regular, Color.WHITE); val hint = Look.text(23f, Look.regular, Color.WHITE)
    }
}
