package dev.tenshell.system

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.provider.AlarmClock
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.animation.LinearInterpolator
import dev.tenshell.ui.Look
import dev.tenshell.ui.early
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Quick Settings: comes down behind the finger, its last row first, and lies over the app or home. */
class Sheet(context: Context, private val status: Status) : View(context) {
    private class Tile(val icon: String, val name: String, val on: () -> Boolean = { false }, val second: () -> String? = { null }, val single: Boolean = false, val page: () -> Unit, val press: () -> Unit)

    private val window: Overlay
    /** Where the sheet's foot is, 0 to [FOOT]. */
    private var foot = 0f
        set(v) { field = v; if (visibility != VISIBLE && v > 0f) visibility = VISIBLE; invalidate() }
    var open = false; private set
    private var page = 0f
    private var slide: ValueAnimator? = null
    private var turn: ValueAnimator? = null
    private var lit = -1          // cell: tile * 2, + 1 for its name
    private var down = -1
    private var brightUntil = 0L

    private val tiles: List<Tile> get() = listOfNotNull(
        Tile("gear-fill", "Settings", single = true, page = { go(Settings.ACTION_SETTINGS) }, press = { go(Settings.ACTION_SETTINGS) }),
        Tile("broadcast", "Mobile network", { status.sim && status.data && !status.airplane }, { if (!status.sim) "No SIM card" else status.carrier.ifEmpty { null } }, page = { go(Settings.ACTION_NETWORK_OPERATOR_SETTINGS) }, press = status::toggleData),
        Tile("wifi-high", "Wi-Fi", { status.wifi }, { if (status.wifi) status.wifiName ?: "Not connected" else null }, page = { go(Settings.ACTION_WIFI_SETTINGS) }, press = status::toggleWifi),
        Tile("lightbulb-fill", "Flashlight", { status.torch }, single = true, page = status::toggleTorch, press = status::toggleTorch),
        Tile("alarm-fill", "Alarm", { status.alarm != 0L }, { status.alarm.takeIf { it != 0L }?.let { Bar.clock(context, it).let { (t, h) -> "$t $h".trim() } } }, page = { go(AlarmClock.ACTION_SHOW_ALARMS) }, press = { go(AlarmClock.ACTION_SHOW_ALARMS) }),
        Tile(if (status.profile == "Normal") "bell-fill" else if (status.quiet) "bell-slash-fill" else "vibrate-fill", "Notifications", { status.profile != "Normal" }, { status.profile }, page = { go(Settings.ACTION_SOUND_SETTINGS) }, press = status::nextProfile),
        Tile("bluetooth", "Bluetooth", { status.bluetooth }, { if (status.bluetoothUsed) "Connected" else null }, page = { go(Settings.ACTION_BLUETOOTH_SETTINGS) }, press = status::toggleBluetooth),
        Tile("battery-vertical-full-fill", "Battery saving", { status.saving }, page = { go(Settings.ACTION_BATTERY_SAVER_SETTINGS) }, press = status::toggleSaving),
        Tile("airplane-tilt-fill", "Airplane Mode", { status.airplane }, page = { go(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }, press = status::toggleAirplane),
        Tile("share-network-fill", "Mobile Hotspot", { status.hotspot }, page = { go("android.settings.TETHER_SETTINGS") }, press = status::toggleHotspot),
        Tile("map-pin-fill", "Location Services", { status.location }, page = { go(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }, press = status::toggleLocation),
        Tile("sun-fill", "Brightness", second = { "${(status.brightness * 100).roundToInt()}%" }, page = ::bright, press = ::bright),
        if (status.hasNfc) Tile("contactless-payment", "NFC", { status.nfc }, page = { go(Settings.ACTION_NFC_SETTINGS) }, press = status::toggleNfc) else null,
    )
    private val pages get() = (tiles.size + PER - 1) / PER

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val date = Look.text(30f, Look.regular, Color.WHITE)
    private val net = Look.text(30f, Look.regular, Color.WHITE, Paint.Align.RIGHT)
    private val name = Look.text(26f, Look.semibold, Color.WHITE)
    private val second = Look.text(25f, Look.regular, 0xFF969696.toInt())

    init {
        visibility = GONE
        isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false
        window = Overlay(context, this, "TenShellSheet", android.view.WindowManager.LayoutParams.MATCH_PARENT, touch = true)
    }

    fun close() { slide?.cancel(); window.close() }

    // ---- the finger

    private var caught = 0f
    /** The finger, on its way down from the top edge at [y]. Nothing shows for its first 100 px. */
    fun pull(y: Float) { slide?.cancel(); if (foot == 0f) { page = 0f; lit = -1 }; foot = (y - 100f).coerceIn(0f, FOOT) }
    /** Any pull that brought it out opens it, unless the finger was going back; [v] in px a ms. */
    fun letGo(v: Float) { if (foot > 0f && v > -0.3f) show(v) else hide(v) }
    fun toggle() { if (open) hide(0f) else { page = 0f; lit = -1; show(0f) } }

    private fun show(v: Float) {
        open = true; window.keys = true; status.read()
        // 0 for a slow pull, 1 for a flick.
        val quick = ((abs(v) - 0.5f) / 1.5f).coerceIn(0f, 1f)
        val from = foot; val past = FOOT + (0.02f + 0.02f * quick) * (FOOT - from)
        if (from >= FOOT) return
        run(from, past, 400L - (170 * quick).toLong(), { sin(PI / 2 * it).toFloat() }) { run(past, FOOT, 150, LinearInterpolator()) {} }
    }

    fun hide(v: Float) {
        open = false; window.keys = false; down = -1
        if (foot <= 0f) { visibility = GONE; return }
        val moving = v < -0.15f
        run(foot, 0f, if (moving) 250 else (205 + 75 * (foot / FOOT)).toLong(), if (moving) LinearInterpolator() else TimeInterpolator { (1 - cos(PI / 2 * it)).toFloat() }) { visibility = GONE }
    }

    private fun run(from: Float, to: Float, ms: Long, curve: TimeInterpolator, then: () -> Unit) {
        slide?.cancel()
        slide = ValueAnimator.ofFloat(from, to).apply {
            duration = ms; interpolator = curve
            addUpdateListener { foot = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() {
                var cut = false
                override fun onAnimationCancel(a: Animator) { cut = true }
                override fun onAnimationEnd(a: Animator) { if (!cut) then() }
            })
            start()
        }
    }

    private var x0 = 0f; private var y0 = 0f; private var way = 0; private var page0 = 0f
    private var speed: VelocityTracker? = null

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x; val y = e.y
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { speed?.recycle(); speed = VelocityTracker.obtain() }
        speed?.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                x0 = x; y0 = y; way = 0; lit = -1; page0 = page; turn?.cancel()
                if (open) slide?.let { if (it.isRunning) it.cancel() }
                caught = foot
                if (brightUntil != 0L) { if (y in 200f..330f) { way = 3; slideBright(x) } else { brightUntil = 0L; way = 4 } }
                else down = cell(x, y)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (way == 0 && abs(x - x0) > SLOP && abs(x - x0) > abs(y - y0) && y0 < foot) { way = 1; down = -1 }
                else if (way == 0 && abs(y - y0) > SLOP) { way = 2; down = -1 }
                when (way) {
                    1 -> { page = (page0 - (x - x0) / 720f).let { p -> if (p < 0f) p / 6 else if (p > pages - 1) pages - 1 + (p - pages + 1) / 6 else p }; invalidate() }
                    2 -> foot = (caught + minOf(0f, y - y0)).coerceAtLeast(0f)
                    3 -> slideBright(x)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                speed?.computeCurrentVelocity(1)
                val vx = speed?.xVelocity ?: 0f; val vy = speed?.yVelocity ?: 0f
                val tapped = e.actionMasked == MotionEvent.ACTION_UP
                when (way) {
                    1 -> {
                        val moved = (x0 - x) / 720f
                        val to = when { abs(vx) > 0.5f -> page0 - Math.signum(vx); abs(moved) > 1 / 6f -> page0 + Math.signum(moved); else -> page0 }
                        turnTo(to.roundToInt().coerceIn(0, pages - 1))
                    }
                    2 -> if (y < y0 && vy < 0.3f) hide(vy) else show(0f)
                    0 -> if (tapped) { if (y > FOOT || y > 530f) hide(0f) else if (down >= 0) act(down) }
                }
                down = -1; invalidate()
            }
        }
        return true
    }

    /** One pace, 1.8 px a ms, however far it has to go. */
    private fun turnTo(p: Int) {
        turn?.cancel()
        turn = ValueAnimator.ofFloat(page, p.toFloat()).apply {
            duration = (abs(p - page) * 720f / 1.8f).toLong(); interpolator = LinearInterpolator()
            addUpdateListener { page = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    private fun cell(x: Float, y: Float): Int {
        val row = ((y - 100f) / 110f).toInt()
        if (y < 100f || row > 3 || (y - 100f) % 110f > 90f) return -1
        val col = if (x < 358f) 0 else 1; val left = LEFT[col]
        if (x < left || x > left + 318f) return -1
        val n = page.roundToInt() * PER + row * 2 + col
        return if (n in tiles.indices) n * 2 + if (x > left + 94f) 1 else 0 else -1
    }

    private fun act(cell: Int) { val t = tiles.getOrNull(cell / 2) ?: return; if (cell % 2 == 1) t.page() else t.press(); invalidate() }

    private fun go(action: String) {
        hide(0f)
        try { context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Go.plain()) } catch (e: Exception) { Log.w(TAG, "open $action: $e") }
    }

    private fun bright() { brightUntil = System.currentTimeMillis() + 4000; invalidate(); postDelayed(dimOut, 4000) }
    private val dimOut = Runnable { if (brightUntil != 0L && System.currentTimeMillis() >= brightUntil - 20) { brightUntil = 0L; invalidate() } }
    private fun slideBright(x: Float) { status.brightness = ((x - 116f) / 540f).coerceIn(0f, 1f); shown = ((x - 116f) / 540f).coerceIn(0f, 1f); removeCallbacks(dimOut); bright() }
    private var shown = -1f

    // ---- the keys

    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        val last = tiles.size * 2 - 1
        when (code) {
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_ESCAPE -> { if (e.repeatCount == 0) hide(0f) }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val first = page.roundToInt() * PER * 2
                lit = when {
                    lit < 0 -> first
                    code == KeyEvent.KEYCODE_DPAD_UP -> if (lit - 4 >= first) lit - 4 else lit
                    code == KeyEvent.KEYCODE_DPAD_DOWN -> if (lit + 4 <= minOf(last, first + PER * 2 - 1)) lit + 4 else lit
                    else -> {
                        val step = if (code == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                        // A tile that is one button takes one step.
                        val one = tiles[lit / 2].single
                        var to = if (one) lit / 2 * 2 + if (step > 0) 2 else -1 else lit + step
                        val edge = if (step > 0) lit % 4 >= (if (one) 2 else 3) else lit % 4 == 0
                        if (edge) {
                            val p = page.roundToInt() + step
                            if (p !in 0 until pages) lit else { turnTo(p); (p * PER * 2).coerceAtMost(last) }
                        } else { to = to.coerceIn(0, last); if (tiles[to / 2].single) to / 2 * 2 else to }
                    }
                }
                invalidate()
            }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> if (e.repeatCount == 0 && lit >= 0) act(lit)
            else -> return super.onKeyDown(code, e)
        }
        return true
    }

    // ---- drawing

    override fun onDraw(c: Canvas) {
        val k = (foot / FOOT).coerceIn(0f, 1f)
        fill.color = Color.BLACK; fill.alpha = (102 * k).roundToInt(); c.drawRect(0f, 0f, 720f, 720f, fill)
        if (foot <= 0f) return
        fill.color = Color.BLACK; c.drawRect(0f, 0f, 720f, maxOf(foot, 81f), fill)
        c.save(); c.clipRect(0f, 81f, 720f, maxOf(foot, 81f)); c.translate(0f, foot - FOOT)
        val all = tiles
        if (pages > 1) for (n in 0 until pages) {
            val now = n == page.roundToInt(); fill.color = if (now) Color.WHITE else 0xFF646464.toInt()
            c.drawCircle(360f - (pages - 1) * 9f + n * 18f, 89f, if (now) 2.5f else 3.5f, fill)
        }
        for ((n, t) in all.withIndex()) {
            val x = LEFT[n % 2] + (n / PER - page) * 720f; val y = 100f + n % PER / 2 * 110f
            if (x > 720f || x < -320f) continue
            tile(c, t, x, y, if (down / 2 == n && down >= 0) down else if (lit / 2 == n && lit >= 0) lit else -1)
        }
        fill.color = 0xFF2E2E2E.toInt()
        for (y in intArrayOf(551, 561, 571)) c.drawRect(334f, y - 1f, 383f, y + 1f, fill)
        if (brightUntil != 0L) slider(c)
        c.restore()
        val now = Date()
        c.drawText(SimpleDateFormat("EEEE, MMMM d", Locale.getDefault()).format(now), 6f, 71f, date)
        val network = when { status.airplane -> "Airplane Mode"; !status.sim -> "No SIM card"; status.service -> status.carrier; else -> "No service" }
        c.drawText(network, 712f, 71f, net)
        fill.color = 0xFF404040.toInt(); c.drawRect(0f, 79f, 720f, 81f, fill)
        Bar.draw(c, context, status)
    }

    private fun tile(c: Canvas, t: Tile, x: Float, y: Float, press: Int) {
        val on = t.on()
        fun back(l: Float, r: Float, part: Int) {
            fill.color = if (press >= 0 && (t.single || press % 2 == part)) Look.FOCUS else if (part == 0 && on && !t.single) 0xFF2F2F2F.toInt() else 0xFF1D1D1D.toInt()
            c.drawRect(l, y, r, y + 90f, fill)
        }
        if (t.single) back(x, x + 318f, 0) else { back(x, x + 90f, 0); back(x + 99f, x + 318f, 1) }
        if (on) { fill.color = Look.ACCENT; c.drawRect(x, y + 86f, x + 90f, y + 90f, fill) }
        Look.icon(c, t.icon, x + 45f, y + 45f, 64f, if (on) Look.ACCENT else Color.WHITE)
        val under = t.second(); val left = x + 114f
        c.drawText(TextUtils.ellipsize(t.name, name, 196f, TextUtils.TruncateAt.END).toString(), left, y + if (under == null) 54f else 40f, name)
        if (under != null) c.drawText(TextUtils.ellipsize(under, second, 196f, TextUtils.TruncateAt.END).toString(), left, y + 77f, second)
    }

    private val round = RectF()
    private fun slider(c: Canvas) {
        fill.color = 0xF0101010.toInt(); c.drawRect(0f, 200f, 720f, 330f, fill)
        val at = if (shown >= 0f) shown else status.brightness; val x = 116f + 540f * at
        Look.icon(c, "sun-fill", 58f, 265f, 56f, Color.WHITE)
        fill.color = 0xFF505050.toInt(); c.drawRect(116f, 263f, 656f, 267f, fill)
        fill.color = Look.ACCENT; round.set(116f, 263f, x, 267f); c.drawRect(round, fill)
        fill.color = 0xFFDADADA.toInt(); c.drawCircle(x, 265f, 20f, fill)
    }

    private companion object { const val FOOT = 585f; const val PER = 8; const val SLOP = 12f; val LEFT = floatArrayOf(26f, 373f) }
}
