package dev.tenshell.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.format.DateFormat
import android.view.View
import android.view.WindowInsets
import dev.tenshell.home.HomeActivity
import dev.tenshell.ui.Look
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The status bar: battery left, the time in the middle, the radios right. Black over an app, clear on home. */
class Bar(context: Context, private val status: Status) : View(context) {
    private val ticks = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) = invalidate() }
    private val window = Overlay(context, this, "TenShellBar", HEIGHT, touch = false)

    init {
        context.registerReceiver(ticks, IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) })
        // An app that fills the screen has no bar.
        setOnApplyWindowInsetsListener { _, i -> alpha = if (i.isVisible(WindowInsets.Type.statusBars())) 1f else 0f; i }
    }

    fun close() { context.unregisterReceiver(ticks); window.close() }

    /** The battery as a number, while the finger peeks. */
    var percent = false
        set(on) { if (field != on) { field = on; invalidate() } }

    override fun onDraw(c: Canvas) {
        if (!HomeActivity.inFront && AppLift.current?.taken != true) c.drawColor(Color.BLACK)
        draw(c, context, status, percent)
    }

    companion object {
        const val HEIGHT = 40
        private const val INK = 0xFFDADADA.toInt()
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

        fun draw(c: Canvas, context: Context, s: Status, percent: Boolean = false, locked: Boolean = false) {
            if (percent) { val t = "${s.level}"; c.drawText(t, 10f, 30f, digits); c.drawText("%", 11f + digits.measureText(t), 30f, sign) } else battery(c, s)
            var x = 92f
            fun mark(name: String) { Look.icon(c, name, x, 20f, 32f, INK); x += 36f }
            if (s.airplane) mark("airplane-tilt-fill")
            if (s.alarm != 0L) mark("alarm-fill")
            if (s.quiet) mark("bell-slash-fill") else if (s.profile != "Normal") mark("vibrate-fill")
            if (s.bluetooth) mark("bluetooth")
            if (locked) Look.icon(c, "lock", 360f, 20f, 26f, INK)
            else {
                val (t, h) = clock(context, System.currentTimeMillis())
                val w = time.measureText(t); val left = 360f - w / 2 - if (h.isEmpty()) 0f else 0f
                c.drawText(t, left, 32f, time)
                if (h.isNotEmpty()) c.drawText(h, left + w + 4f, 32f, half)
            }
            var r = 711f
            if (s.wifi && s.wifiBars >= 0) { wifi(c, r - 38f, s.wifiBars); r -= 43f }
            if (s.airplane) return
            if (!s.sim || !s.service) { line.color = 0xFFD62020.toInt(); line.strokeWidth = 4.5f; c.drawLine(r - 25f, 9f, r - 3f, 31f, line); c.drawLine(r - 25f, 31f, r - 3f, 9f, line); return }
            if (s.data && s.dataType.isNotEmpty() && s.wifiBars < 0) { c.drawText(s.dataType, r, 30f, kind); r -= kind.measureText(s.dataType) + 5f }
            for (n in 0 until 5) {
                fill.color = INK; fill.alpha = if (n < s.bars + 1) 255 else 90
                val h = 9f + n * 4.75f; c.drawRect(r - 34f + n * 7f, 33f - h, r - 29f + n * 7f, 33f, fill)
            }
        }

        private fun battery(c: Canvas, s: Status) {
            line.color = INK; line.strokeWidth = 3f
            box.set(11.5f, 9.5f, 57f, 30.5f); c.drawRoundRect(box, 2f, 2f, line)
            fill.color = INK; c.drawRect(58.5f, 14f, 61.5f, 26f, fill)
            fill.color = when { s.charging -> INK; s.level <= 15 -> 0xFFD62020.toInt(); s.level <= 20 -> 0xFFF2C500.toInt(); else -> INK }
            c.drawRect(14f, 12f, 14f + 40.5f * s.level / 100f, 28f, fill)
            if (!s.charging) return
            path.rewind(); path.moveTo(38f, 6f); path.lineTo(27f, 21.5f); path.lineTo(33.5f, 21.5f); path.lineTo(30.5f, 34f); path.lineTo(42f, 17.5f); path.lineTo(35.5f, 17.5f); path.close()
            line.color = Color.BLACK; line.strokeWidth = 3f; c.drawPath(path, line)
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
