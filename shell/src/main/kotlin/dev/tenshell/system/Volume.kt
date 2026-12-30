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
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import dev.tenshell.kit.Act
import dev.tenshell.kit.Dialog
import dev.tenshell.ui.Look
import dev.tenshell.ui.early
import dev.tenshell.ui.loud
import kotlin.math.ceil

/**
 * BB10's strip for the volume, in place of Android's: at the top edge, what is turned up and how far, and under it
 * the music with its keys. There at once, gone a second after the last key, three with music.
 */
class Volume(context: Context, private val playing: Playing) : View(context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val awake = context.getSystemService(PowerManager::class.java)
    private val window: Overlay
    private var stream = AudioManager.STREAM_MUSIC
    private var name = ""; private var steps = 15; private var level = 0; private var muted = false
    private var music = false
    private var lit = -1; private var pressed = -1; private var sliding = false
    private val out = Runnable { hide() }

    private val word = Look.text(36.4f, Look.regular, 0xFF808080.toInt())
    private val said = Look.text(36.4f, Look.regular, Color.WHITE)
    private val p = Paint(); private val art = Paint(Paint.FILTER_BITMAP_FLAG); private val box = RectF()

    private val control = object : IVolumeController.Stub() {
        override fun volumeChanged(of: Int, flags: Int) { post { if (flags and AudioManager.FLAG_SHOW_UI != 0) show(of) else if (visibility == VISIBLE && of == stream && !sliding) read() } }
        override fun masterMuteChanged(flags: Int) {}
        override fun setLayoutDirection(d: Int) {}
        override fun dismiss() { post { hide() } }
        override fun setA11yMode(mode: Int) {}
        override fun displaySafeVolumeWarning(flags: Int) { post { if (flags and (AudioManager.FLAG_SHOW_UI or AudioManager.FLAG_SHOW_UI_WARNINGS) != 0) { hide(); loud.ask() } } }
        override fun displayCsdWarning(what: Int, ms: Int) { post { hide(); loud.told() } }
    }
    private val loud = Loud(context) { audio.disableSafeMediaVolume(); audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }
    // The BlackBerry key, while the music stands here, gives it the trackpad.
    private val key = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (visibility == VISIBLE && music) { lit = 2; window.keys = true; awhile(); invalidate() } } }

    // With the screen off LineageOS skips on a held key itself, and only sends the start of a short press: a listener would swallow it.
    private val light = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (i.action == Intent.ACTION_SCREEN_OFF) hide(); heard() } }

    init {
        visibility = GONE; isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false
        window = Overlay(context, this, "TenShellVolume", TOP, touch = true)
        context.registerReceiver(key, IntentFilter(Keys.BAND), Context.RECEIVER_NOT_EXPORTED)
        context.registerReceiver(light, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }, Context.RECEIVER_NOT_EXPORTED)
        playing.heard += ::heard; heard()
        take()
    }
    /** SystemUI sets its own when it starts; ours has to come after. Said to be always there, or Android drops the first press. */
    fun take() = try { audio.volumeController = control; audio.setVolumeControllerLongPressTimeoutEnabled(false); audio.notifyVolumeControllerVisible(control, true) } catch (e: Exception) { Log.w(TAG, "volume: $e"); Unit }
    fun close() { skips(false); hide(); context.unregisterReceiver(key); context.unregisterReceiver(light); loud.close(); window.close() }

    // ---- held keys skip the track; without music Android goes on turning it up or down

    private var skipping = false; private var held = 0L
    private fun skips(on: Boolean) {
        if (on == skipping) return
        skipping = on
        try { sessions.setOnVolumeKeyLongPressListener(if (on) MediaSessionManager.OnVolumeKeyLongPressListener(::hold) else null, if (on) Handler(Looper.getMainLooper()) else null) } catch (e: SecurityException) { Log.w(TAG, "volume: $e") }
    }
    private fun hold(e: KeyEvent) {
        // Android calls it held sooner than BB10 does; let go before that, it was a press like any other.
        if (e.action == KeyEvent.ACTION_UP && held != e.downTime) { sessions.dispatchAdjustVolume(AudioManager.USE_DEFAULT_STREAM_TYPE, if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI); return }
        if (e.action != KeyEvent.ACTION_DOWN || held == e.downTime || e.eventTime - e.downTime < HOLD) return
        held = e.downTime
        if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP) playing.next() else if (e.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) playing.back()
        if (awake.isInteractive) show(AudioManager.STREAM_MUSIC)
    }
    private fun heard() { skips(playing.on && awake.isInteractive); if (visibility == VISIBLE) { size(); invalidate() } }

    // ---- what it shows

    private fun show(of: Int) {
        if (!awake.isInteractive || ShellService.power?.visibility == VISIBLE || loud.up) return
        stream = of; read(); size()
        if (visibility != VISIBLE) { lit = -1; pressed = -1; visibility = VISIBLE }
        awhile()
    }
    private fun read() {
        steps = audio.getStreamMaxVolume(stream).coerceIn(1, 100); level = audio.getStreamVolume(stream); muted = level == 0 || audio.isStreamMute(stream)
        name = when (stream) {
            AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_BLUETOOTH_SCO -> ""
            AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM -> "Notifications Volume"
            AudioManager.STREAM_ALARM -> "Alarm Volume"
            else -> where()
        }
        invalidate()
    }
    private fun where() = when (try { audio.getAudioDevicesForAttributes(MEDIA).firstOrNull()?.type } catch (e: Exception) { null }) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID -> "Bluetooth Volume"
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Headphone Volume"
        AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET -> "Headset Volume"
        AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC, AudioDeviceInfo.TYPE_HDMI_EARC -> "HDMI Volume"
        AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL, AudioDeviceInfo.TYPE_AUX_LINE -> "Line Out Volume"
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker Volume"
        else -> "Media Volume"
    }
    private fun size() { music = playing.now != null; window.tall = if (music) TOP + MUSIC else TOP; Band.up(context, this, visibility == VISIBLE && music) }
    private fun awhile() { removeCallbacks(out); if (!sliding && pressed < 0) postDelayed(out, if (music) 3000 else 1000); Band.up(context, this, visibility == VISIBLE && music) }
    private fun hide() {
        removeCallbacks(out); if (visibility != VISIBLE) return
        visibility = GONE; window.keys = false; sliding = false; pressed = -1; lit = -1
        Band.up(context, this, false)
    }

    private val from get() = if (name.isEmpty()) 88f else 88f + word.measureText(name)

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        p.color = 0xE6000000.toInt(); c.drawRect(0f, 0f, 720f, h - 7f, p)
        p.color = 0xFF191919.toInt(); c.drawRect(0f, h - 7f, 720f, h - 5f, p)
        for ((n, a) in SHADE.withIndex()) { p.color = a shl 24; c.drawRect(0f, h - 5f + n, 720f, h - 4f + n, p) }
        Look.mark(c, if (muted) "speaker-slash-fill" else "speaker-high-fill", 40f, 40f, GREY)
        if (name.isNotEmpty()) c.drawText(name, 80f, 53f, word)
        val w = (END - from - 2f * (steps - 1)) / steps; val full = if (muted) 0 else level
        for (n in 0 until steps) { p.color = if (n < full) Color.WHITE else 0xFF282828.toInt(); val x = from + n * (w + 2f); c.drawRect(x, 38f, x + w, 42f, p) }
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

    // ---- the finger and the trackpad

    private fun at(x: Float, y: Float) = if (!music || y < 82f) -1 else if (x < 464f) 0 else ((x - 472f) / 80f).toInt().coerceIn(0, 2) + 1
    private fun slide(x: Float) {
        val least = audio.getStreamMinVolume(stream)
        val to = ceil((x - from) / (END - from) * steps).toInt().coerceIn(least, steps)
        if (to != level || muted) { level = to; muted = to == 0; audio.setStreamVolume(stream, to, 0); invalidate() }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lit = -1; if (e.y < 80f) { sliding = e.x > from - 24f; if (sliding) slide(e.x) } else pressed = at(e.x, e.y); removeCallbacks(out); invalidate() }
            MotionEvent.ACTION_MOVE -> if (sliding) slide(e.x) else if (at(e.x, e.y) != pressed) { pressed = -1; invalidate() }
            MotionEvent.ACTION_UP -> { val n = pressed; pressed = -1; sliding = false; invalidate(); awhile(); if (n >= 0) press(n) }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; sliding = false; invalidate(); awhile() }
        }
        return true
    }
    private fun press(n: Int) {
        when (n) {
            0 -> { val m = playing.now ?: return; hide(); try { m.sessionActivity?.send(Go.plain()) ?: context.packageManager.getLaunchIntentForPackage(m.packageName)?.let { context.startActivity(it, Go.plain()) } } catch (e: Exception) { Log.w(TAG, "player: $e") } }
            1 -> playing.back(); 2 -> playing.turn(); 3 -> playing.next()
        }
    }
    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (loud(code)) return false
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> lit = maxOf(0, lit - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> lit = minOf(3, lit + 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0 && lit >= 0) press(lit)
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_ENDCALL -> { hide(); return true }
            else -> return false
        }
        awhile(); invalidate(); return true
    }

    private companion object {
        const val TOP = 80; const val MUSIC = 122; const val END = 704f; const val HOLD = 600L; const val GREY = 0xFFDADADA.toInt()
        val SHADE = intArrayOf(138, 92, 55, 28, 9)
        val MEDIA: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    }
}

/** Android wants a word before headphones go loud. BB10 has words for it, and a card. */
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
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (loud(code)) return false
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ENDCALL) card.dismiss() else card.key(code, e)
        return true
    }
}

/** Something stands over the app that the BlackBerry key goes to. */
object Band {
    private val who = mutableSetOf<Any>()
    fun up(context: Context, of: Any, on: Boolean) {
        val was = who.isNotEmpty(); if (on) who += of else who -= of
        if (who.isNotEmpty() != was) context.sendBroadcast(Intent(Keys.BAND_UP).setPackage(context.packageName).putExtra("up", !was).addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
    }
}
