package dev.tenshell.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.IVolumeController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import dev.tenshell.kit.Act
import dev.tenshell.kit.Dialog
import dev.tenshell.kit.Glide
import dev.tenshell.ui.Look
import dev.tenshell.ui.back
import dev.tenshell.ui.early
import dev.tenshell.ui.loud
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin

/**
 * BlackBerry 10's volume strip, in place of Android's, with music controls below. It appears at once
 * and hides two seconds after the last key, or three seconds with music. The arrow, or a pull down,
 * opens a row for each of the phone's other volumes.
 */
class Volume(context: Context, private val playing: Playing) : View(context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val awake = context.getSystemService(PowerManager::class.java)
    private val window: Overlay
    /** One volume. [still] is true when Android keeps it silent together with the ringtone. */
    private class Line(val stream: Int, val icon: String, val name: String) { var least = 0; var steps = 15; var level = 0; var still = false }
    /** The volume in use first, then the others. */
    private var lines = listOf(Line(AudioManager.STREAM_MUSIC, "speaker-high-fill", "Media"))
    private var music = false
    /** True while the other volumes are open. [grow] is how far, 0 to 1. */
    private var more = false
    private val grow = Glide { invalidate() }
    /** The trackpad's place: 0 to 3 in the music controls, [ARROW], or [ROW] plus the line. */
    private var lit = -1; private var pressed = -1; private var sliding = -1
    private val out = Runnable { hide() }

    private val word = Look.text(36.4f, Look.regular, 0xFF808080.toInt())
    private val said = Look.text(36.4f, Look.regular, Color.WHITE)
    private val p = Paint(); private val art = Paint(Paint.FILTER_BITMAP_FLAG); private val box = RectF()

    private val control = object : IVolumeController.Stub() {
        override fun volumeChanged(of: Int, flags: Int) { post { if (flags and AudioManager.FLAG_SHOW_UI != 0) show(of) else if (visibility == VISIBLE && sliding < 0) read() } }
        override fun masterMuteChanged(flags: Int) {}
        override fun setLayoutDirection(d: Int) {}
        override fun dismiss() { post { hide() } }
        override fun setA11yMode(mode: Int) {}
        override fun displaySafeVolumeWarning(flags: Int) { post { if (flags and (AudioManager.FLAG_SHOW_UI or AudioManager.FLAG_SHOW_UI_WARNINGS) != 0) { hide(); loud.ask() } } }
        override fun displayCsdWarning(what: Int, ms: Int) { post { hide(); loud.told() } }
    }
    private val loud = Loud(context) { audio.disableSafeMediaVolume(); audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }
    // The BlackBerry key gives the trackpad to the music controls, or opens the other volumes.
    private val key = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (visibility == VISIBLE) { window.keys = true; if (music && lit < 0 && !more) lit = 2 else { open(true); lit = ROW }; awhile(); invalidate() } } }

    // Remove the long press listener with the screen off, when LineageOS handles held volume keys.
    private val light = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_SCREEN_OFF) hide(); heard() } }

    init {
        visibility = GONE; isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false
        window = Overlay(context, this, "TenShellVolume", TOP, touch = true, outside = true)
        context.registerReceiver(key, IntentFilter(Keys.BAND), Context.RECEIVER_NOT_EXPORTED)
        context.registerReceiver(light, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }, Context.RECEIVER_NOT_EXPORTED)
        playing.heard += ::heard; heard()
        take()
    }
    /** Must run after SystemUI sets its volume controller. Reported as always visible, so no press is dropped. */
    fun take() = try { audio.volumeController = control; audio.setVolumeControllerLongPressTimeoutEnabled(false); audio.notifyVolumeControllerVisible(control, true) } catch (e: Exception) { Log.w(TAG, "volume: $e"); Unit }
    fun close() { skips(false); hide(); context.unregisterReceiver(key); context.unregisterReceiver(light); loud.close(); window.close() }

    // ---- Holding a volume key skips tracks while music plays

    private var skipping = false; private var held = 0L
    private fun skips(on: Boolean) {
        if (on == skipping) return
        skipping = on
        try { sessions.setOnVolumeKeyLongPressListener(if (on) MediaSessionManager.OnVolumeKeyLongPressListener(::hold) else null, if (on) Handler(Looper.getMainLooper()) else null) } catch (e: SecurityException) { Log.w(TAG, "volume: $e") }
    }
    private fun hold(e: KeyEvent) {
        // Android's long press is shorter than ours, so an earlier release still changes the volume.
        if (e.action == KeyEvent.ACTION_UP && held != e.downTime) { sessions.dispatchAdjustVolume(AudioManager.USE_DEFAULT_STREAM_TYPE, if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); return }
        if (e.action != KeyEvent.ACTION_DOWN || held == e.downTime || e.eventTime - e.downTime < HOLD) return
        held = e.downTime
        if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP) playing.next() else if (e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) playing.back()
        if (awake.isInteractive) show(AudioManager.STREAM_MUSIC)
    }
    private fun heard() { skips(playing.on && awake.isInteractive); if (visibility == VISIBLE) { size(); invalidate() } }

    // ---- Display

    private fun show(of: Int) {
        if (!awake.isInteractive || ShellService.power?.visibility == VISIBLE || loud.up) return
        if (visibility != VISIBLE || !more || lines.none { it.stream == of }) gather(of)
        read(); size()
        if (visibility != VISIBLE) { lit = -1; pressed = -1; visibility = VISIBLE }
        awhile()
    }
    private fun gather(of: Int) {
        val call = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
        val first = when (of) { AudioManager.STREAM_SYSTEM -> AudioManager.STREAM_RING; AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_BLUETOOTH_SCO, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM -> of; else -> AudioManager.STREAM_MUSIC }
        val talk = first == AudioManager.STREAM_VOICE_CALL || first == AudioManager.STREAM_BLUETOOTH_SCO
        val all = (if (call && !talk) listOf(AudioManager.STREAM_VOICE_CALL) else emptyList()) + listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM)
        lines = (listOf(first) + all.filter { it != first }).map { when (it) {
            AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_BLUETOOTH_SCO -> Line(it, "phone-fill", "Call")
            AudioManager.STREAM_RING -> Line(it, "phone-call-fill", "Ringtone")
            AudioManager.STREAM_NOTIFICATION -> Line(it, "bell-fill", "Notifications")
            AudioManager.STREAM_ALARM -> Line(it, "alarm-fill", "Alarm")
            else -> Line(it, "speaker-high-fill", where())
        } }
    }
    private fun read() {
        val quiet = audio.ringerModeInternal != AudioManager.RINGER_MODE_NORMAL
        for (l in lines) {
            l.steps = audio.getStreamMaxVolume(l.stream).coerceIn(1, 100); l.least = audio.getStreamMinVolume(l.stream)
            l.still = quiet && l.stream == AudioManager.STREAM_NOTIFICATION
            l.level = if (l.still || audio.isStreamMute(l.stream)) 0 else audio.getStreamVolume(l.stream)
        }
        invalidate()
    }
    private fun where() = when (try { audio.getAudioDevicesForAttributes(MEDIA).firstOrNull()?.type } catch (e: Exception) { null }) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID -> "Bluetooth"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Headphone"
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET -> "Headset"
        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI"
        AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE -> "Line Out"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
        else -> "Media"
    }
    private val room get() = (lines.size - 1) * TOP
    /** The window is full height while the rows are open or moving, so nothing is laid out in between. */
    private fun size() { music = playing.now != null; window.tall = TOP + (if (more || grow.at > 0f) room else 0) + if (music) MUSIC else 0; Band.up(context, this, visibility == VISIBLE) }
    private fun awhile() { removeCallbacks(out); if (way == 0 && pressed < 0) postDelayed(out, if (more) 5000 else if (music) 3000 else 2000); Band.up(context, this, visibility == VISIBLE) }
    private fun open(on: Boolean) {
        more = on; size(); if (on) window.keys = true; if (!on && lit >= ROW) lit = ARROW
        grow.go(if (on) 1f else 0f, 300f * abs((if (on) 1f else 0f) - grow.at), ease = { sin(PI / 2 * it).toFloat() }) { size() }
    }
    private fun hide() {
        removeCallbacks(out); if (visibility != VISIBLE) return
        visibility = GONE; window.keys = false; sliding = -1; way = 0; pressed = -1; lit = -1; more = false; grow.set(0f); size()
    }

    /** Where the blocks start: after the strip's own name, or after the longest name once the rows are open. */
    private fun from(): Float {
        val l = lines[0]; val own = if (l.name == "Call") 88f else 88f + word.measureText(l.name + " Volume")
        return own + (88f + lines.maxOf { word.measureText(it.name) } - own) * grow.at
    }

    override fun onDraw(c: Canvas) {
        val down = room * grow.at; val h = TOP + down + if (music) MUSIC else 0
        p.color = 0xE6000000.toInt(); c.drawRect(0f, 0f, 720f, h - 7f, p)
        p.color = 0xFF191919.toInt(); c.drawRect(0f, h - 7f, 720f, h - 5f, p)
        for ((n, a) in SHADE.withIndex()) { p.color = a shl 24; c.drawRect(0f, h - 5f + n, 720f, h - 4f + n, p) }
        val from = from()
        if (down > 0f) {
            c.save(); c.clipRect(0f, TOP - 7f, 720f, h - (if (music) MUSIC else 7))
            for (n in 1 until lines.size) { val y = TOP * n - room + down; c.save(); c.translate(0f, y); line(c, n, from); c.restore() }
            c.restore()
        }
        c.save(); if (down > 0f) c.clipRect(0f, 0f, 720f, TOP - 7f); line(c, 0, from); c.restore()
        if (lit == ARROW) { p.color = Look.FOCUS; c.drawRect(648f, 4f, 712f, 68f, p) }
        c.save(); c.rotate(180f * grow.at, 680f, 40f); Look.icon(c, "caret-down-bold", 680f, 40f, 34f, if (pressed == ARROW) 0xFF1BB1E6.toInt() else GREY); c.restore()
        c.translate(0f, down)
        if (!music) return
        p.color = 0xFF414141.toInt(); c.drawRect(0f, 80f, 720f, 82f, p)
        if (lit == 0) { p.color = Look.FOCUS; c.drawRect(2f, 84f, 118f, 200f, p) }
        val b = playing.cover
        if (b != null) { val k = minOf(104f / b.width, 104f / b.height); val x = b.width * k / 2; val y = b.height * k / 2; box.set(60f - x, 142f - y, 60f + x, 142f + y); c.drawBitmap(b, null, box, art) }
        else { p.color = 0xFF282828.toInt(); c.drawRect(8f, 90f, 112f, 194f, p); Look.icon(c, "music-note-fill", 60f, 142f, 60f, GREY) }
        val a = playing.artist; val t = playing.title; val room = 464f - 128f
        if (a.isEmpty() || t.isEmpty()) c.drawText(Look.short(a + t, said, room).toString(), 128f, 155f, said)
        else { c.drawText(Look.short(a, said, room).toString(), 128f, 133f, said); c.drawText(Look.short(t, said, room).toString(), 128f, 177f, said) }
        for (n in 1..3) {
            val x = 432f + n * 80f
            if (lit == n) { p.color = Look.FOCUS; c.drawRect(x - 38f, 104f, x + 38f, 180f, p) }
            Look.mark(c, when (n) { 1 -> "skip-back-fill"; 3 -> "skip-forward-fill"; else -> if (playing.on) "pause-fill" else "play-fill" }, x, 142f, if (pressed == n) 0xFF1BB1E6.toInt() else GREY)
        }
    }

    private fun line(c: Canvas, n: Int, from: Float) {
        val l = lines[n]; val on = lit == ROW + n
        if (on) { p.color = Look.FOCUS; c.drawRect(0f, if (n == 0) 0f else -6f, 720f, TOP - 7f, p) }
        if (n > 0) { p.color = 0xFF414141.toInt(); c.drawRect(0f, -7f, 720f, -5f, p) }
        val grey = if (l.still) 0xFF4A4A4A.toInt() else GREY
        Look.mark(c, if (l.level == 0 && l.icon.startsWith("speaker")) "speaker-slash-fill" else l.icon, 40f, 40f, grey)
        word.color = if (on) Color.WHITE else if (l.still) 0xFF4A4A4A.toInt() else 0xFF808080.toInt()
        // The strip alone says "Speaker Volume", or nothing in a call. Open, each row has its short name.
        val short = if (l.name == "Call" && n == 0) grow.at else 1f
        if (short > 0f) { val a = word.alpha; word.alpha = (a * short).toInt(); c.drawText(l.name, 80f, 53f, word); word.alpha = a }
        if (n == 0 && l.name != "Call" && grow.at < .25f) { val a = word.alpha; word.alpha = (a * (1 - 4 * grow.at)).toInt(); c.drawText(" Volume", 80f + word.measureText(l.name), 53f, word); word.alpha = a }
        val w = (END - from - 2f * (l.steps - 1)) / l.steps
        for (k in 0 until l.steps) { p.color = if (k < l.level) Color.WHITE else if (on) 0x40FFFFFF else 0xFF282828.toInt(); val x = from + k * (w + 2f); c.drawRect(x, 38f, x + w, 42f, p) }
    }

    // ---- Touch and trackpad

    private fun at(x: Float, top: Float): Int { val y = top - room * grow.at; return if (top < 73f && x > 640f) ARROW else if (!music || y < 82f) -1 else if (x < 464f) 0 else ((x - 472f) / 80f).toInt().coerceIn(0, 2) + 1 }
    private fun put(l: Line, to: Int) {
        if (l.still || to == l.level) return
        l.level = to; audio.setStreamVolume(l.stream, to, 0); invalidate()
    }
    private fun slide(x: Float) { val l = lines[sliding]; val from = from(); put(l, ceil((x - from) / (END - from) * l.steps).toInt().coerceIn(l.least, l.steps)) }

    // 1 moves a level, 2 pulls the rows open or closed, 3 is a touch that has not moved.
    private var way = 0; private var x0 = 0f; private var y0 = 0f; private var grown = 0f
    private val speed = VelocityTracker.obtain()
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { if (more) hide(); return true }
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear()
        speed.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lit = -1; way = 3; x0 = e.x; y0 = e.y; grow.stop(); grown = grow.at; pressed = at(x0, y0); removeCallbacks(out)
                val n = (y0 / TOP).toInt(); sliding = if (pressed < 0 && n <= (lines.size - 1) * grown && x0 > from() - 24f) n else -1
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(e.x - x0); val dy = abs(e.y - y0)
                if (way == 3 && maxOf(dx, dy) > SLOP) { pressed = -1; if (dx > dy && sliding >= 0) way = 1 else if (dy > dx) { way = 2; sliding = -1; if (!more) { more = true; size() } } }
                if (way == 1) slide(e.x) else if (way == 2) grow.set((grown + (e.y - y0) / room).coerceIn(0f, 1f))
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                speed.computeCurrentVelocity(1)
                val n = pressed; val was = way; val up = e.actionMasked == MotionEvent.ACTION_UP; pressed = -1; way = 0
                if (was == 2) { if (up && grow.at == 0f && e.y < y0) { hide(); return true }; open(if (grown < .5f) speed.yVelocity > -.3f else e.y >= y0) }
                else if (up && was == 3 && sliding >= 0) slide(e.x)
                if (was != 2 && grow.at > 0f && grow.at < 1f) open(more)
                sliding = -1; invalidate(); awhile(); postDelayed({ if (visibility == VISIBLE && sliding < 0) read() }, 200)
                if (up && n >= 0) press(n)
            }
        }
        return true
    }
    private fun press(n: Int) {
        when (n) {
            0 -> { val m = playing.now ?: return; hide(); try { m.sessionActivity?.send(Go.plain()) ?: context.packageManager.getLaunchIntentForPackage(m.packageName)?.let { context.startActivity(it, Go.plain()) } } catch (e: Exception) { Log.w(TAG, "player: $e") } }
            1 -> playing.back(); 2 -> playing.turn(); 3 -> playing.next()
            ARROW -> { open(!more); awhile() }
        }
    }
    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun dispatchKeyEvent(e: KeyEvent) = back(e) { hide() } || super.dispatchKeyEvent(e)
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (loud(code)) return false
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { val by = if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1; if (lit >= ROW) lines[lit - ROW].let { put(it, (it.level + by).coerceIn(it.least, it.steps)) } else if (lit != ARROW) lit = (lit + by).coerceIn(0, 3) }
            KeyEvent.KEYCODE_DPAD_UP -> lit = if (lit > ROW) lit - 1 else if (lit >= ROW) lit else if (more && lit != ARROW) ROW + lines.size - 1 else ARROW
            KeyEvent.KEYCODE_DPAD_DOWN -> lit = if (lit == ARROW) { if (!more) open(true); ROW } else if (lit >= ROW) { if (lit - ROW < lines.size - 1) lit + 1 else if (music) 2 else lit } else { hide(); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0 && lit in 0..ARROW) press(lit)
            KeyEvent.KEYCODE_ENDCALL -> { hide(); return true }
            else -> return false
        }
        awhile(); invalidate(); return true
    }

    private companion object {
        const val TOP = 80; const val MUSIC = 122; const val END = 640f; const val ARROW = 4; const val ROW = 10; const val SLOP = 12f; const val HOLD = 600L; const val GREY = 0xFFDADADA.toInt()
        val SHADE = intArrayOf(138, 92, 55, 28, 9)
        val MEDIA: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    }
}

/** BlackBerry 10's dialog for Android's loud headphone volume warning. */
private class Loud(context: Context, private val yes: () -> Unit) : FrameLayout(context) {
    private val card = Dialog(context)
    private val window: Overlay
    init {
        visibility = GONE; isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false; addView(card)
        window = Overlay(context, this, "TenShellLoud", WindowManager.LayoutParams.MATCH_PARENT, touch = true)
    }
    val up get() = card.up
    fun close() = window.close()
    fun ask() = open("Unsafe Volume Level", "To prevent possible hearing damage, do not listen at high volume levels for long periods.", Act("Cancel", "x") {}, Act("OK", "check") { yes() })
    fun told() = open("Unsafe Volume Level", "You have listened at high volume for a long time.", Act("OK", "check") {})
    private fun open(title: String, words: String, vararg acts: Act) { if (card.up) return; visibility = VISIBLE; window.keys = true; card.ask(title, words, *acts); watch() }
    private fun watch() { if (card.up) postDelayed(::watch, 60) else { window.keys = false; postDelayed({ if (!card.up) visibility = GONE }, 180) } }
    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun dispatchKeyEvent(e: KeyEvent) = back(e) { card.dismiss() } || super.dispatchKeyEvent(e)
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (loud(code)) return false
        if (code == KeyEvent.KEYCODE_ENDCALL) card.dismiss() else card.key(code, e)
        return true
    }
}

/** Tracks overlays over the app that should get the BlackBerry key. */
object Band {
    private val who = mutableSetOf<Any>()
    fun up(context: Context, of: Any, on: Boolean) {
        val was = who.isNotEmpty(); if (on) who += of else who -= of
        if (who.isNotEmpty() != was) context.sendBroadcast(Intent(Keys.BAND_UP).setPackage(context.packageName).putExtra("up", !was).addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
    }
}
