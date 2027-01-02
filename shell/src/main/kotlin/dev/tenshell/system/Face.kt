package dev.tenshell.system

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.app.Notification
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.text.StaticLayout
import android.text.TextUtils
import android.text.format.DateUtils
import android.util.Log
import android.view.View
import android.view.animation.DecelerateInterpolator
import dev.tenshell.home.Dock
import dev.tenshell.hub.Notices
import dev.tenshell.kit.Desk
import dev.tenshell.ui.Look
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Lock screen content: time, date, notifications, next event or music, and camera, as on a BlackBerry Classic. */
class Face(context: Context) : View(context) {
    private val guard = context.getSystemService(KeyguardManager::class.java)
    private val bright get() = Look.wallpaper != null

    // ---- Notifications by app

    class Group(val name: String, val icon: Drawable?, val items: List<StatusBarNotification>)
    var groups = listOf<Group>(); private set
    /** The app whose messages are shown beside its icon. */
    var shown: Group? = null; private set
    /** The message pressed once. A second press opens it. */
    var asked: String? = null; private set
    private var rows = listOf<Row>()
    private var missed = 0
    private class Row(val item: StatusBarNotification, val top: Float, val bottom: Float)

    fun notes() {
        groups = Notices.active().groupBy { if (it.packageName == context.packageName) it.notification.channelId else it.packageName }.map { (key, l) ->
            val sorted = l.sortedByDescending { it.postTime }
            Group(key, try { sorted[0].notification.smallIcon?.loadDrawable(context)?.mutate()?.apply { setTint(WHITE) } } catch (e: Exception) { null }, sorted)
        }.sortedByDescending { it.items[0].postTime }.take(5)
        // Android's missed call notification has no count, so read it from the call log.
        if (groups.any { g -> g.items.any { it.notification.category == Notification.CATEGORY_MISSED_CALL } }) Desk.work.execute {
            val n = try { context.contentResolver.query(android.provider.CallLog.Calls.CONTENT_URI, arrayOf("_id"), "type=3 AND new=1", null, null)?.use { it.count } ?: 0 } catch (e: SecurityException) { 0 }
            post { if (n != missed) { missed = n; invalidate() } }
        }
        shown = shown?.let { s -> groups.firstOrNull { it.name == s.name } }
        invalidate()
    }

    /** The vertical position of icon [n]. The column is centred between the top of the clock and the camera. */
    private fun iconY(n: Int) = 369f - (groups.size - 1) * PITCH / 2 + n * PITCH - 23f

    fun iconAt(x: Float, y: Float) = if (x > 128f) null else groups.withIndex().firstOrNull { (n, _) -> y in iconY(n) - 35f..iconY(n) + 82f }?.value
    fun messageAt(x: Float, y: Float) = if (shown == null || x < 128f) null else rows.firstOrNull { y in it.top..it.bottom }?.item

    private var words: ValueAnimator? = null
    /** The opacity of the messages and how far they have slid behind the line. */
    private var ink = 1f; private var gone = 0f

    fun open(g: Group?) {
        words?.cancel(); asked = null
        if (g == null) {
            if (shown == null) return
            words = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 370; interpolator = null
                addUpdateListener { val t = it.animatedValue as Float; ink = 1 - t; gone = 150f * DecelerateInterpolator().getInterpolation(t); if (t == 1f) { shown = null; gone = 0f; ink = 1f; at = at.takeIf { a -> a !in 100..199 } ?: NONE }; invalidate() }
                start()
            }
            return
        }
        shown = g; gone = 0f
        words = ValueAnimator.ofFloat(0f, 1f).apply { duration = 210; interpolator = null; addUpdateListener { ink = it.animatedValue as Float; invalidate() }; start() }
    }
    fun ask(n: StatusBarNotification) { asked = n.key; invalidate() }
    fun rest() { words?.cancel(); shown = null; asked = null; gone = 0f; ink = 1f; at = NONE; hold = 0L; dim = 0f; invalidate() }

    private fun hidden(n: StatusBarNotification) = guard.isDeviceSecure && n.notification.visibility != Notification.VISIBILITY_PUBLIC &&
        Settings.Secure.getInt(context.contentResolver, "lock_screen_allow_private_notifications", 1) == 0

    // ---- Next event and music

    private var event: List<String>? = null
    private val playing get() = ShellService.playing
    val music get() = playing?.now != null

    /** Reloads the next event. Called every minute and when the screen turns on. */
    fun look() {
        Desk.work.execute {
            val next = try { nextEvent() } catch (e: Exception) { Log.w(TAG, "event: $e"); null }
            post {
                event = next
                invalidate()
            }
        }
    }

    private fun nextEvent(): List<String>? {
        val now = System.currentTimeMillis()
        val end = Calendar.getInstance().apply { add(Calendar.DATE, 2); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis
        val i = CalendarContract.Instances.BEGIN; val e = CalendarContract.Instances.END
        CalendarContract.Instances.query(context.contentResolver, arrayOf(i, e, CalendarContract.Instances.ALL_DAY), now, end).use { c ->
            var best = longArrayOf(Long.MAX_VALUE, 0)
            while (c?.moveToNext() == true) if (c.getInt(2) == 0 && c.getLong(0) > now && c.getLong(0) < best[0]) best = longArrayOf(c.getLong(0), c.getLong(1))
            if (best[0] == Long.MAX_VALUE) return null
            val min = ((best[1] - best[0]) / 60000).toInt(); val (t, h) = Bar.clock(context, best[0])
            val long = listOfNotNull(if (min >= 60) "${min / 60} hr" else null, if (min % 60 > 0) "${min % 60} min" else null).joinToString(" ")
            val wait = ((best[0] - now + 59999) / 60000).toInt()
            return listOf("Next event", "$t $h".trim() + if (long.isEmpty()) "" else " ($long)", if (!DateUtils.isToday(best[0])) "Tomorrow" else if (wait < 60) "In $wait min" else "Today")
        }
    }

    /** The music button at this point. 0 is previous, 1 is play or pause, 2 is next. */
    fun playAt(x: Float, y: Float): Int? = if (!music || shown != null || y !in 408f..492f) null else (0..2).firstOrNull { x in PLAY + it * 88f - 44f..PLAY + it * 88f + 44f }
    fun play(n: Int) { when (n) { 0 -> playing?.back(); 2 -> playing?.next(); else -> playing?.turn() } }

    // ---- Trackpad focus: icons, messages (from 100), music buttons (from 200) and camera

    var at = NONE
        set(n) { if (field != n) { field = n; invalidate() } }
    /** Moves focus one trackpad step. */
    fun step(dx: Int, dy: Int) {
        val icons = groups.indices.toList(); val texts = if (shown != null) rows.indices.map { 100 + it } else emptyList(); val plays = if (music && shown == null) listOf(200, 201, 202) else emptyList()
        at = when {
            at == NONE -> icons.firstOrNull() ?: plays.getOrNull(1) ?: CAMERA
            at == CAMERA -> if (dy < 0 || dx < 0) plays.lastOrNull() ?: texts.lastOrNull() ?: icons.lastOrNull() ?: CAMERA else CAMERA
            at in 200..202 -> if (dx != 0) (at + dx).coerceIn(200, 202).let { if (it == at && dx < 0) icons.firstOrNull() ?: it else it } else if (dy > 0) CAMERA else icons.firstOrNull() ?: at
            at in 100..199 -> if (dx < 0) groups.indexOfFirst { it.name == shown?.name }.coerceAtLeast(0) else if (at + dy in texts) at + dy else if (dy > 0) CAMERA else at
            dx > 0 -> texts.firstOrNull() ?: plays.firstOrNull() ?: CAMERA
            at + dy in icons -> at + dy
            dy > 0 -> CAMERA
            else -> at
        }
    }

    // ---- Holding for the camera dims the screen and fills a ring

    private var hold = 0L; private var dim = 0f; private var let: ValueAnimator? = null
    var holding = false; private set
    /** The current dimming, with [dims] called when it changes. */
    val dimmed get() = dim
    var dims: () -> Unit = {}
    fun hold(on: Boolean) {
        let?.cancel(); holding = on
        if (on) { hold = SystemClock.uptimeMillis(); invalidate() }
        else { val from = dim; hold = 0L; let = ValueAnimator.ofFloat(from, 0f).apply { duration = 100; addUpdateListener { dim = it.animatedValue as Float; dims(); invalidate() }; start() } }
    }

    // ---- Drawing

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = WHITE; strokeWidth = 3f }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private fun glow(p: android.text.TextPaint) = p.apply { setShadowLayer(4f, 0f, 1f, 0xA0000000.toInt()) }
    private val half = glow(Look.text(46f, Look.regular, 0xFFD6D6D6.toInt()))
    private val date = glow(Look.text(39.6f, Look.regular, WHITE))
    private val small = glow(Look.text(23.2f, Look.regular, WHITE))
    private val count = glow(Look.text(36f, Look.semibold, WHITE, Paint.Align.CENTER))
    private val head = glow(Look.text(30.5f, Look.semibold, WHITE))
    private val plain = glow(Look.text(30f, Look.regular, WHITE))
    private val title = glow(Look.text(30f, Look.regular, WHITE))
    private val body = glow(Look.text(26.8f, Look.light, WHITE))
    private val age = glow(Look.text(26f, Look.regular, WHITE, Paint.Align.RIGHT))
    private val hint = glow(Look.text(26.8f, Look.lightItalic, WHITE))
    private val full = RectF(0f, 0f, 720f, 720f); private val disc = RectF()

    override fun onDraw(c: Canvas) {
        val now = System.currentTimeMillis()
        val held = if (hold != 0L) (SystemClock.uptimeMillis() - hold).toFloat() else -1f
        if (held >= 0f) { dim = (held / 300f).coerceIn(0f, 1f); if (held < 400f) dims(); if (held < 1700f) postInvalidateOnAnimation() }
        val clear = 1 - dim; val low = 1 - .7f * dim
        c.drawColor(Color.BLACK)
        fill.shader = null; fill.color = Color.BLACK; fill.alpha = (low * 255).toInt()
        if (bright) Look.wallpaper?.let { c.drawBitmap(it, null, full, fill) }
        val layer = if (dim > 0f) c.saveLayerAlpha(full, (clear * 255).toInt()) else c.save()
        time(c, now); column(c); if (shown != null) messages(c, now) else beside(c)
        c.restoreToCount(layer)
        if (shown == null) {
            if (at == CAMERA) { fill.color = Look.FOCUS; c.drawRect(596f, 612f, 704f, 712f, fill) }
            c.save(); c.translate(624f, 642f); fill.color = Color.WHITE; fill.alpha = (low * 255).toInt(); c.drawPath(Dock.CAMERA, fill); c.restore()
        }
        if (held > 350f) ring(c, ((held - 350f) / 200f).coerceIn(0f, 1f), ((held - 600f) / 1000f).coerceIn(0f, 1f))
    }

    private fun time(c: Canvas, now: Long) {
        val (t, h) = Bar.clock(context, now); val open = shown != null
        val base = if (open) 104f else 221f; val high = if (open) 64f else 111f
        Look.clock.shader = LinearGradient(0f, base - high, 0f, base, 0xFFEBEBEB.toInt(), 0xFFD0D0D0.toInt(), Shader.TileMode.CLAMP)
        Look.clock.setShadowLayer(4f, 0f, 1f, 0xA0000000.toInt())
        val end = Look.time(c, t, 155f, base, high)
        Look.clock.clearShadowLayer(); Look.clock.shader = null
        if (h.isNotEmpty()) { c.save(); c.translate(end + if (open) 5f else 8.5f, base - 1f); if (open) c.scale(.577f, .577f); c.drawText(h, 0f, 0f, half); c.restore() }
        c.drawText(SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(now)), 152f, if (open) 130f else 258f, if (open) small else date)
    }

    private fun column(c: Canvas) {
        for ((n, g) in groups.withIndex()) {
            val y = iconY(n)
            if (at == n) { fill.color = Look.FOCUS; c.drawRect(12f, y - 35f, 116f, y + 82f, fill) }
            g.icon?.let { it.alpha = 230; it.setBounds(37, (y - 27).toInt(), 91, (y + 27).toInt()); it.draw(c) }
            c.drawText("${g.items.sumOf { maxOf(1, it.notification.number, if (it.notification.category == Notification.CATEGORY_MISSED_CALL) missed else 0) }}", 64.5f, y + 73f, count)
        }
    }

    /** Draws the line pointing at the icon, with the messages to its right. */
    private fun messages(c: Canvas, now: Long) {
        val list = shown!!.items; val iy = iconY(groups.indexOfFirst { it.name == shown?.name }.coerceAtLeast(0))
        val top = minOf(189f, iy - 32f); val found = ArrayList<Row>(); var y = 189f; var foot = iy + 32f
        c.save(); c.clipRect(140f, 0f, 720f, 720f); c.translate(-gone, 0f)
        for ((n, i) in list.withIndex()) {
            val e = i.notification.extras; val private = hidden(i)
            val text = if (private) "Unlock to view" else (e.getCharSequence(Notification.EXTRA_TEXT) ?: "").toString().trim()
            val told = StaticLayout.Builder.obtain(text, 0, text.length, body, 554).setMaxLines(2).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build()
            val tall = 60f + 29f * told.lineCount.coerceAtLeast(1)
            // Show how many more messages there are after the last one that fits.
            val more = list.size - n
            if (n >= 8 || y + tall > (if (more > 1) 672f else 712f)) { hint.alpha = alpha(1f); c.drawText(if (more == 1) "One more message" else "$more more messages", 153f, y + 8f, hint); foot = maxOf(foot, y + 20f); break }
            if (at == 100 + n) { fill.color = Look.FOCUS; fill.alpha = alpha(1f); c.drawRect(140f, y, 720f, y + tall, fill) }
            if (asked == i.key) { hint.alpha = alpha(1f); c.drawText("Tap to open", 160f, y + tall / 2 + 13f, hint) }
            else {
                val ago = ago(i.notification.`when`.takeIf { it > 0 } ?: i.postTime, now)
                age.alpha = alpha(1f); c.drawText(ago, 707f, y + 33f, age)
                title.alpha = alpha(1f); c.drawText(Look.short((e.getCharSequence(Notification.EXTRA_TITLE) ?: "").toString(), title, 540f - age.measureText(ago)).toString(), 151f, y + 35f, title)
                body.alpha = alpha(.96f)
                for (l in 0 until told.lineCount) c.drawText(told.text, told.getLineStart(l), told.getLineEnd(l), 153f, y + 78f + 29f * l, body)
            }
            found += Row(i, y, y + tall); foot = maxOf(foot, y + tall + 8f); y += tall + 34f
        }
        c.restore(); rows = found
        val p = Path(); p.moveTo(138.5f, top); p.lineTo(138.5f, iy - 17f); p.lineTo(121.5f, iy + 1f); p.lineTo(138.5f, iy + 19f); p.lineTo(138.5f, maxOf(foot, iy + 32f)); c.drawPath(p, line)
    }
    private fun alpha(k: Float) = (ink * k * 255).toInt()

    /** Draws the music and its buttons beside the icons, or else the next event. */
    private fun beside(c: Canvas) {
        val m = playing?.takeIf { it.now != null }
        if (m != null) {
            c.drawText(Look.short(m.title, head, 552f).toString(), 152f, 355f, head)
            c.drawText(Look.short(m.artist, plain, 552f).toString(), 152f, 391f, plain)
            val on = m.on
            for (n in 0..2) {
                val x = PLAY + n * 88f
                if (at == 200 + n) { fill.color = Look.FOCUS; c.drawRect(x - 42f, 408f, x + 42f, 492f, fill) }
                Look.icon(c, when (n) { 0 -> "skip-back-fill"; 2 -> "skip-forward-fill"; else -> if (on) "pause-fill" else "play-fill" }, x, 450f, 46f, WHITE)
            }
            return
        }
        val e = event ?: return
        c.drawText(e[0], 151f, 355f, head); c.drawText(e[1], 152f, 391f, plain); c.drawText(e[2], 152f, 429f, plain)
    }

    private fun ago(at: Long, now: Long): String {
        val min = (now - at) / 60000; val day = Calendar.getInstance().apply { add(Calendar.DATE, -1) }; val then = Calendar.getInstance().apply { timeInMillis = at }
        return when {
            min < 1 -> "Now"
            min < 60 -> "$min min ago"
            DateUtils.isToday(at) -> Bar.clock(context, at).let { (t, h) -> "$t $h".trim() }
            then[Calendar.YEAR] == day[Calendar.YEAR] && then[Calendar.DAY_OF_YEAR] == day[Calendar.DAY_OF_YEAR] -> "Yesterday"
            else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(at))
        }
    }

    private fun ring(c: Canvas, k: Float, part: Float) {
        ring.strokeWidth = 57f; ring.color = 0xFF3D3D3D.toInt(); ring.alpha = (k * 255).toInt(); c.drawCircle(360f, 360f, 172.5f, ring)
        ring.strokeWidth = 37f; ring.color = if (part >= 1f) 0xFF006D91.toInt() else 0xFF888888.toInt(); disc.set(360f - 172.5f, 360f - 172.5f, 360f + 172.5f, 360f + 172.5f)
        if (part > 0f) c.drawArc(disc, -90f, 360f * part, false, ring)
        c.save(); c.translate(279f, 298f); c.scale(161f / 52f, 124.5f / 40f); fill.color = Color.WHITE; fill.alpha = (k * 255).toInt(); c.drawPath(Dock.CAMERA, fill); c.restore()
    }

    companion object {
        const val WHITE = 0xFFF5F5F5.toInt()
        private const val PITCH = 120f; private const val PLAY = 180f
        const val NONE = -1; const val CAMERA = 300
        /** How long a hold takes to fill the ring, in ms. */
        const val FULL = 1600L
    }
}
