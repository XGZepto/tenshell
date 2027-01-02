package dev.tenshell.hub

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.text.format.DateUtils
import dev.tenshell.kit.Act
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Page.Companion.W
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.ui.Look
import kotlin.math.abs

/** An ongoing item as in BlackBerry 10's Transfers list, such as a download, navigation or a timer. */
class Going(private val context: Context, val note: StatusBarNotification) : Row("going${note.key}", (if (note.notification.extras.run { getInt(Notification.EXTRA_PROGRESS_MAX) > 0 || getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE) }) 112f else 88f) * Type.k) {
    private val x = note.notification.extras
    private val app = if (note.packageName == context.packageName) "Clock" else AppTalk.label(context, note.packageName)
    /** Measured values, such as a timer or a workout, each with a label. */
    private val measured = measured(context, note.notification)
    private val told = x.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().ifEmpty { app }
    private val title = measured.singleOrNull()?.label?.toString()?.takeIf { it.isNotEmpty() && told == app } ?: told
    private val word = (x.getCharSequence(Notification.EXTRA_TEXT) ?: x.getCharSequence(Notification.EXTRA_SUB_TEXT))?.toString().orEmpty().replace('\n', ' ')
    private val end = x.getInt(Notification.EXTRA_PROGRESS_MAX); private val at = x.getInt(Notification.EXTRA_PROGRESS)
    private val some = x.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE)
    private val counts = x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER); private val down = x.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN)
    private val glyph: Bitmap? = Glyphs.of(context, note.packageName, note.notification.smallIcon)

    /** Shown at the top of the Hub because it has progress or a running time. */
    val moves = measured.isNotEmpty() || end > 0 || some || counts || note.notification.category in setOf(Notification.CATEGORY_NAVIGATION, Notification.CATEGORY_PROGRESS, Notification.CATEGORY_STOPWATCH) || note.notification.flags and Notification.FLAG_PROMOTED_ONGOING != 0 || note.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0 && RUNS.containsMatchIn("$told $word")

    override val name get() = title
    override val about get() = app
    override fun open() { Notices.fire(context, note.notification.contentIntent) }
    override fun acts() = listOfNotNull(if (note.notification.contentIntent != null) Act("Open", "arrow-square-out", "O") { open() } else null) + Notices.acts(context, note)

    override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
        val k = Type.k; val p = l.paint; val soft = if (lit) 0xD0FFFFFF.toInt() else l.colors.second
        glyph?.let { Look.glyph(c, it, 49f, y + tall / 2 - 1f, 64f, if (lit) Color.WHITE else HubItems.BLUE) }
        small.color = soft; small.textAlign = Paint.Align.RIGHT; small.textSkewX = -.2f
        c.drawText(app, 700f, y + 36f * k, small); val room = 700f - small.measureText(app) - 16f - 94f; small.textSkewX = 0f
        big.color = if (lit) Color.WHITE else l.colors.text; Look.short(title, big, room).let { c.drawText(it, 0, it.length, 94f, y + 38f * k, big) }
        var low = y + 74f * k
        if (end > 0 || some) {
            val t = y + 54f * k; p.color = if (lit) 0x40FFFFFF else if (l.colors.bright) 0xFFD2D2D2.toInt() else 0xFF464646.toInt(); c.drawRect(94f, t, 700f, t + 8f, p)
            p.color = if (lit) Color.WHITE else Look.ACCENT
            if (some) { val s = (SystemClock.uptimeMillis() % 1600) / 1600f; val m = 94f + 606f * (1 - abs(2 * s - 1)) * .75f; c.drawRect(m, t, m + 151f, t + 8f, p); l.postInvalidateOnAnimation() }
            else c.drawRect(94f, t, 94f + 606f * (at.toFloat() / end).coerceIn(0f, 1f), t + 8f, p)
            low = y + 94f * k
        }
        val text = if (measured.size > 1) measured.joinToString("  ") { "${it.label} ${value(it.value, l)}" } else word
        val right = when {
            measured.size == 1 -> value(measured[0].value, l)
            counts -> { val gone = System.currentTimeMillis() - note.notification.`when`; l.postInvalidateDelayed(1000 - abs(gone) % 1000); DateUtils.formatElapsedTime(maxOf(0L, if (down) -gone else gone) / 1000) }
            end > 0 -> "${at * 100L / end}%"
            else -> ""
        }
        c.drawText(right, 700f, low, small)
        small.textAlign = Paint.Align.LEFT; Look.short(text, small, 590f - small.measureText(right)).let { c.drawText(it, 0, it.length, 94f, low, small) }
        p.color = l.colors.bandRule; c.drawRect(0f, y + tall - 2f, W, y + tall, p)
    }

    private fun value(v: Notification.Metric.MetricValue, l: ListPage): String {
        if (v !is Notification.Metric.TimeDifference) return v.toValueString(context).run { listOfNotNull(textVariants().firstOrNull(), subtext()).joinToString(" ") }
        val stopped = v.pausedDuration
        val ms = if (stopped != null) stopped.toMillis() else {
            val gone = v.zeroTime?.let { System.currentTimeMillis() - it.toEpochMilli() } ?: v.zeroElapsedRealtime?.let { SystemClock.elapsedRealtime() - it } ?: 0
            l.postInvalidateDelayed(1000 - abs(gone) % 1000); if (v.isTimer) -gone else gone
        }
        return (if (ms < 0) "-" else "") + DateUtils.formatElapsedTime(abs(ms) / 1000)
    }

    companion object {
        /** A running time such as 12:34, for example the length of a recording. */
        private val RUNS = Regex("\\b\\d{1,2}:\\d{2}\\b")
        private val big = Look.words(34f, Look.regular, 0); private val small = Look.words(24f, Look.regular, 0)
        fun measured(context: Context, n: Notification): List<Notification.Metric> = try { (Notification.Builder.recoverBuilder(context, n).style as? Notification.MetricStyle)?.metrics.orEmpty() } catch (e: RuntimeException) { emptyList() }
    }
}
