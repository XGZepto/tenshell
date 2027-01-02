package dev.tenshell.system

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.text.format.DateFormat
import android.os.SystemClock
import android.view.CompositionSamplingListener
import android.view.Display
import android.view.SurfaceControl
import android.view.View
import android.view.WindowInsets
import dev.tenshell.ui.Look
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The transparent status bar, with battery, time and radios. Its text is dark on light apps and light on dark. */
class Bar(context: Context, private val status: Status) : View(context) {
    private val ticks = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = invalidate() }
    private val window = Overlay(context, this, "TenShellBar", HEIGHT, touch = false)

    init {
        context.registerReceiver(ticks, IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) })
        // Hide the bar while an app is full screen.
        setOnApplyWindowInsetsListener { _, i -> animate().alpha(if (i.isVisible(WindowInsets.Type.statusBars())) 1f else 0f).setDuration(150).start(); i }
    }

    // ---- Background colour

    /** Text shade for the left, middle and right parts of the bar. 1 is light text and 0 is dark text. */
    private val shades = floatArrayOf(1f, 1f, 1f)
    private inner class Part(val n: Int, val from: Int, val to: Int) : CompositionSamplingListener(context.mainExecutor) {
        private var turn: ValueAnimator? = null
        private var goal = 1f; private var seen = -1f; private val had = HashMap<String, Float>()
        private val look = Runnable { onSampleCollected(seen) }
        override fun onSampleCollected(luma: Float) {
            seen = luma
            if (SystemClock.uptimeMillis() < known) return
            // Two separate thresholds stop flicker on medium colours.
            go(if (luma > .6f) 0f else if (luma in 0f..<.5f) 1f else return)
        }
        private fun go(to: Float) {
            if (goal == to) return
            goal = to; turn?.cancel()
            turn = ValueAnimator.ofFloat(shades[n], to).apply { duration = 60; addUpdateListener { shades[n] = it.animatedValue as Float; invalidate() }; start() }
        }
        fun keep(who: String) { had[who] = goal }
        fun knows(who: String) = who in had
        fun expect(who: String) { go(had[who] ?: return); removeCallbacks(look); postDelayed(look, 210) }
        fun stop() { unregister(this); turn?.cancel() }
    }
    private var known = 0L
    private fun inks(who: String) = "$who ${resources.configuration.uiMode}"
    /** Saves the text shade for the app being left, or for home (""). */
    fun leaving(who: String) = parts.forEach { it.keep(inks(who)) }
    /** Applies the saved text shade of the app being opened, before its pixels are sampled. */
    fun coming(who: String) { if (parts.any { it.knows(inks(who)) }) known = SystemClock.uptimeMillis() + 200; parts.forEach { it.expect(inks(who)) } }
    private val parts = listOf(Part(0, 0, 200), Part(1, 280, 460), Part(2, 600, 720))
    private var sampled: SurfaceControl? = null

    /** Samples the brightness of the pixels below the bar. */
    private fun sample() {
        val now = viewRootImpl?.surfaceControl?.takeIf { it.isValid } ?: return
        if (now === sampled) return
        sampled = now
        for (p in parts) { CompositionSamplingListener.unregister(p); CompositionSamplingListener.register(p, Display.DEFAULT_DISPLAY, now, Rect(p.from, 0, p.to, HEIGHT)) }
    }

    fun close() { parts.forEach { it.stop() }; context.unregisterReceiver(ticks); window.close() }

    /** Shows the battery as a number during a swipe up. */
    var percent = false
        set(on) {
            if (field == on) return
            field = on; change?.cancel()
            change = ValueAnimator.ofFloat(digits, if (on) 1f else 0f).apply { duration = 150; addUpdateListener { digits = it.animatedValue as Float; invalidate() }; start() }
        }
    private var digits = 0f
    private var change: ValueAnimator? = null

    // ---- Space at the right for Android's camera and microphone indicator, first a label and then a dot

    private var watched = 0
    private var located = false
    private var aside = 0f
    private var step: ValueAnimator? = null
    private val dot = Runnable { stepAside(DOT) }
    private val back = Runnable { stepAside(if (located) DOT else 0f) }
    private fun stepAside(to: Float) { step?.cancel(); step = ValueAnimator.ofFloat(aside, to).apply { duration = 250; addUpdateListener { aside = it.animatedValue as Float; invalidate() }; start() } }
    private fun watch() {
        if (located != status.located) { located = status.located; if (watched == 0 && status.watched == 0) { removeCallbacks(back); if (located) back.run() else postDelayed(back, 600) } }
        if (watched == status.watched) return
        val more = status.watched > watched; watched = status.watched
        if (watched == 0) { postDelayed(back, 5500); return }
        removeCallbacks(back); if (more) { removeCallbacks(dot); stepAside(TAG + 26f * (watched - 1)); postDelayed(dot, 4200) }
    }

    override fun onDraw(c: Canvas) {
        post(::sample); post(::watch)
        draw(c, context, status, digits, light = shades, aside = aside)
    }

    companion object {
        const val HEIGHT = 40
        private const val TAG = 84f; private const val DOT = 16f
        private val LIGHT = floatArrayOf(1f, 1f, 1f)
        private var INK = 0xFFDADADA.toInt()
        private val mix = ArgbEvaluator()
        private fun blend(from: Int, to: Int, k: Float) = mix.evaluate(k, from, to) as Int
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val time by lazy { Look.text(38f, Look.light, Color.WHITE) }
        private val half by lazy { Look.text(19f, Look.regular, Color.WHITE) }
        private val digits by lazy { Look.text(28f, Look.regular, 0xFFF2F2F2.toInt()) }
        private val sign by lazy { Look.text(21f, Look.regular, 0xFFF2F2F2.toInt()) }
        private val kind by lazy { Look.text(20f, Look.semibold, INK, Paint.Align.RIGHT) }
        private val box = RectF(); private val path = Path()

        fun clock(context: Context, at: Long): Pair<String, String> =
            if (DateFormat.is24HourFormat(context)) SimpleDateFormat("H:mm", Locale.getDefault()).format(Date(at)) to ""
            else SimpleDateFormat("h:mm", Locale.getDefault()).format(Date(at)) to SimpleDateFormat("a", Locale.getDefault()).format(Date(at)).uppercase()

        fun draw(c: Canvas, context: Context, s: Status, percent: Float = 0f, locked: Boolean = false, light: FloatArray = LIGHT, aside: Float = 0f) {
            fun white(n: Int) = blend(0xFF1A1A1A.toInt(), Color.WHITE, light[n])
            fun ink(n: Int) = blend(0xFF262626.toInt(), 0xFFDADADA.toInt(), light[n])
            digits.color = white(0); sign.color = white(0); time.color = white(1); half.color = white(1); INK = ink(0)
            if (percent > 0f) { digits.alpha = (percent * 255).toInt(); sign.alpha = digits.alpha; val t = "${s.level}"; c.drawText(t, 10f, 30f, digits); c.drawText("%", 11f + digits.measureText(t), 30f, sign) }
            if (percent < 1f) { val n = if (percent > 0f) c.saveLayerAlpha(0f, 0f, 70f, 40f, ((1 - percent) * 255).toInt()) else c.save(); battery(c, s, light[0]); c.restoreToCount(n) }
            var x = 92f
            if (!locked) {
            if (dev.tenshell.phone.Lines.front != null && !dev.tenshell.phone.CallActivity.front) { Look.icon(c, "phone-fill", x, 20f, 32f, 0xFF779933.toInt()); x += 36f }
            fun mark(name: String) { Look.icon(c, name, x, 20f, 32f, INK); x += 36f }
            if (s.airplane) mark("airplane-tilt-fill")
            if (s.alarm != 0L) mark("alarm-fill")
            if (s.quiet) mark("bell-slash-fill") else if (s.profile != "Normal") mark("vibrate-fill")
            if (s.bluetooth) mark("bluetooth")
            }
            if (!locked) {
                val (t, h) = clock(context, System.currentTimeMillis())
                val w = time.measureText(t); val left = 360f - w / 2 - if (h.isEmpty()) 0f else 0f
                c.drawText(t, left, 32f, time)
                if (h.isNotEmpty()) c.drawText(h, left + w + 4f, 32f, half)
            }
            INK = ink(2); kind.color = INK
            var r = 711f - aside
            if (s.wifi && s.wifiBars >= 0) { wifi(c, r - 38f, s.wifiBars); r -= 43f }
            if (s.airplane) return
            if (!s.sim || !s.service) { line.color = 0xFFD62020.toInt(); line.strokeWidth = 4.5f; c.drawLine(r - 25f, 9f, r - 3f, 31f, line); c.drawLine(r - 25f, 31f, r - 3f, 9f, line); return }
            if (s.data && s.dataType.isNotEmpty() && s.wifiBars < 0) { c.drawText(s.dataType, r, 30f, kind); r -= kind.measureText(s.dataType) + 5f }
            for (n in 0 until 5) {
                fill.color = INK; fill.alpha = if (n < s.bars + 1) 255 else 90
                val h = 9f + n * 4.75f; c.drawRect(r - 34f + n * 7f, 33f - h, r - 29f + n * 7f, 33f, fill)
            }
        }

        private fun battery(c: Canvas, s: Status, light: Float) {
            line.color = INK; line.strokeWidth = 3f
            box.set(11.5f, 9.5f, 57f, 30.5f); c.drawRoundRect(box, 2f, 2f, line)
            fill.color = INK; c.drawRect(58.5f, 14f, 61.5f, 26f, fill)
            fill.color = when { s.charging -> INK; s.level <= 15 -> 0xFFD62020.toInt(); s.level <= 20 -> 0xFFF2C500.toInt(); else -> INK }
            c.drawRect(14f, 12f, 14f + 40.5f * s.level / 100f, 28f, fill)
            if (!s.charging) return
            path.rewind(); path.moveTo(38f, 6f); path.lineTo(27f, 21.5f); path.lineTo(33.5f, 21.5f); path.lineTo(30.5f, 34f); path.lineTo(42f, 17.5f); path.lineTo(35.5f, 17.5f); path.close()
            line.color = if (light > .5f) Color.BLACK else Color.WHITE; line.strokeWidth = 3f; c.drawPath(path, line)
            fill.color = 0xFFFFC61A.toInt(); c.drawPath(path, fill)
        }

        private fun wifi(c: Canvas, x: Float, bars: Int) {
            val cx = x + 19f; val cy = 31f
            fill.color = INK; c.drawCircle(cx, cy - 1f, 3.2f, fill)
            line.color = INK; line.strokeWidth = 4.2f
            for (n in 1..3) {
                val r = 2f + n * 7.6f
                line.alpha = if (bars >= n + 1 || n == 1) 255 else 90
                box.set(cx - r, cy - r, cx + r, cy + r); c.drawArc(box, -138f, 96f, false, line)
            }
        }
    }
}
