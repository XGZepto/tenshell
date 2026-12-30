package dev.tenshell.system

import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.app.Notification
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.drawable.Drawable
import android.provider.MediaStore
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import dev.tenshell.hub.Notices
import dev.tenshell.ui.Look
import dev.tenshell.ui.early
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * The lock screen's face. Android's own lock stays shut under it, with its PIN pad if there is
 * one: this only lies on top, and clears in a dome of light as the finger goes up.
 */
class Cover(context: Context, private val status: Status) : View(context) {
    private val guard = context.getSystemService(KeyguardManager::class.java)
    private val window: Overlay
    private val shader = RuntimeShader(SUNRISE)
    val up get() = visibility == VISIBLE
    /** The finger has begun to unlock: Android's lock may be gone already, the cover goes when the light is through. */
    private var leaving = false
    private var bouncer = false

    private val ticks = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) { leaving = false; shown = null; rise(0f); if (guard.isKeyguardLocked) up(true) }
            invalidate()
        }
    }

    init {
        visibility = GONE; isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false
        window = Overlay(context, this, "TenShellCover", WindowManager.LayoutParams.MATCH_PARENT, touch = true)
        context.registerReceiver(ticks, IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_SCREEN_OFF) })
        if (guard.isKeyguardLocked) up(true)
    }

    fun close() { context.unregisterReceiver(ticks); move?.cancel(); window.close() }

    /** SystemUI's word on Android's lock: shown, under another window (a call, an alarm), or asking for the PIN. */
    fun lock(showing: Boolean, covered: Boolean, pin: Boolean) {
        val gaveUp = bouncer && !pin && showing
        bouncer = pin
        when {
            gaveUp -> { leaving = false; rise(0f); up(true) }
            leaving -> {}
            covered -> up(false)
            showing && !pin -> up(true)
            !showing -> up(false)
        }
    }

    private fun up(on: Boolean) {
        if (on == up) return
        visibility = if (on) VISIBLE else GONE
        window.keys = on
        if (on) notes()
    }

    // ---- the light

    private var lightX = .5f
    private var lift = 0f
    private var strength = 1f
    private var move: ValueAnimator? = null

    private fun rise(to: Float, full: Float = 1f) {
        lift = to; strength = full
        if (to <= 0f) { setRenderEffect(null); return }
        shader.setFloatUniform("light", lightX, 1 - to); shader.setFloatUniform("strength", full); shader.setFloatUniform("size", width.toFloat(), height.toFloat())
        setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "source"))
    }

    private var reach = 1f
    private var fingerY = 720f

    private fun follow(x: Float, y: Float) {
        lightX = x / 720f; fingerY = y
        if (move == null || move?.isRunning != true && reach == 0f) {
            move = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 300; interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { reach = it.animatedValue as Float; rise(ahead() * reach) }
                start()
            }
        } else rise(ahead() * reach)
    }
    /** The light keeps 200 px above the finger. */
    private fun ahead() = (1 - (fingerY - 200f) / 720f).coerceIn(0f, 1f)

    private fun end(open: Boolean) {
        move?.cancel()
        val from = lift
        move = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (open) 300 else 200; interpolator = LinearInterpolator()
            addUpdateListener { val t = it.animatedValue as Float; if (open) rise(from + (1 - from) * t, 1 - ((t - .5f) * 2).coerceAtLeast(0f)) else rise(from * (1 - t)) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    move = null; reach = 0f
                    if (open) { up(false); rise(0f) ; if (!guard.isKeyguardLocked) leaving = false }
                }
            })
            start()
        }
    }

    private fun ask(then: PendingIntent? = null, page: Intent? = null) {
        leaving = true
        try { Unlock.ask(context, then, page) } catch (e: Exception) { Log.w(TAG, "unlock: $e") }
    }
    private fun open(then: PendingIntent? = null, page: Intent? = null) { ask(then, page); lightX = .5f; end(true) }

    // ---- touch and keys

    private var x0 = 0f; private var y0 = 0f; private var dragging = false; private var pressed = 0

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x; val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = x; y0 = y; dragging = false; pressed = if (y > 610f && x < 120f) 1 else if (y > 610f && x > 600f) 2 else 0; invalidate() }
            MotionEvent.ACTION_MOVE -> {
                // It starts with the finger a quarter of the way up the screen.
                if (!dragging && y0 - y > 24f && y < 540f) { dragging = true; pressed = 0; reach = 0f; move?.cancel(); move = null; invalidate(); if (!leaving) ask() }
                if (dragging) follow(x, y)
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) end(y < 360f && y0 - y > 72f)
                else if (abs(x - x0) < 16f && abs(y - y0) < 16f) tap(x, y)
                pressed = 0; invalidate()
            }
            MotionEvent.ACTION_CANCEL -> { if (dragging) end(false); pressed = 0; invalidate() }
        }
        return true
    }

    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (e.repeatCount == 0 && (e.isPrintingKey || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_DPAD_CENTER)) open()
        return true
    }

    private fun tap(x: Float, y: Float) {
        if (pressed == 1) return open(page = Intent(Intent.ACTION_DIAL))
        if (pressed == 2) {
            // Over the lock, with nothing else opened.
            try { context.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Go.plain()) } catch (e: Exception) { Log.w(TAG, "camera: $e") }
            return
        }
        val list = shown
        if (x > 100f && list != null) {
            val n = ((y - 98f) / 92f).toInt()
            if (y > 98f) list.items.getOrNull(n)?.let { return open(then = it.notification.contentIntent) }
        }
        val n = ((y - 98f) / 78f).toInt()
        shown = if (x < 100f && y > 98f) groups.getOrNull(n).takeIf { it?.name != shown?.name } else null
        invalidate()
    }

    // ---- what came in, by app

    private class Group(val name: String, val icon: Drawable?, val items: List<StatusBarNotification>)
    private var groups = listOf<Group>()
    private var shown: Group? = null

    fun notes() {
        groups = Notices.active().groupBy { it.packageName }.values.map { l ->
            val top = l.maxBy { it.postTime }
            Group(top.packageName, try { top.notification.smallIcon?.loadDrawable(context)?.mutate()?.apply { setTint(Color.WHITE) } } catch (e: Exception) { null }, l.sortedByDescending { it.postTime }.take(4))
        }.sortedByDescending { it.items[0].postTime }.take(6)
        shown = shown?.let { s -> groups.firstOrNull { it.name == s.name } }
        if (up) invalidate()
    }

    private fun hidden(n: StatusBarNotification) = guard.isDeviceSecure && n.notification.visibility != Notification.VISIBILITY_PUBLIC &&
        Settings.Secure.getInt(context.contentResolver, "lock_screen_allow_private_notifications", 1) == 0

    // ---- drawing

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val time = Look.text(122f, Look.light, Color.WHITE)
    private val half = Look.text(40f, Look.light, Color.WHITE)
    private val date = Look.text(38f, Look.regular, Color.WHITE)
    private val count = Look.text(23f, Look.semibold, Color.WHITE, Paint.Align.CENTER)
    private val title = Look.text(25f, Look.semibold, Color.WHITE)
    private val body = Look.text(21f, Look.regular, 0xFFDADADA.toInt())
    private val age = Look.text(19f, Look.regular, 0xFFB4B4B4.toInt(), Paint.Align.RIGHT)
    private val full = RectF(0f, 0f, 720f, 720f)

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        Look.wallpaper?.let { c.drawBitmap(it, null, full, null) }
        fill.color = Color.BLACK; c.drawRect(0f, 0f, 720f, 40f, fill)
        Bar.draw(c, context, status, locked = true)
        for ((n, g) in groups.withIndex()) {
            val y = 118f + n * 78f
            if (shown?.name == g.name) { fill.color = Look.FOCUS; c.drawRect(18f, y - 24f, 90f, y + 48f, fill) }
            g.icon?.let { it.setBounds(38, (y - 16).toInt(), 70, (y + 16).toInt()); it.draw(c) }
            c.drawText("${g.items.size}", 54f, y + 40f, count)
        }
        val list = shown
        if (list == null) {
            val now = System.currentTimeMillis()
            val (t, h) = Bar.clock(context, now)
            c.drawText(t, 150f, 222f, time)
            if (h.isNotEmpty()) c.drawText(h, 160f + time.measureText(t), 222f, half)
            c.drawText(SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date(now)), 150f, 322f, date)
        } else for ((n, i) in list.items.withIndex()) {
            val y = 98f + n * 92f; val e = i.notification.extras; val private = hidden(i)
            fill.color = 0xCC1D1D1D.toInt(); c.drawRect(104f, y, 702f, y + 84f, fill)
            val head = if (private) "New notification" else e.getCharSequence(Notification.EXTRA_TITLE) ?: ""
            c.drawText(TextUtils.ellipsize(head, title, 460f, TextUtils.TruncateAt.END).toString(), 120f, y + 35f, title)
            if (!private) c.drawText(TextUtils.ellipsize((e.getCharSequence(Notification.EXTRA_TEXT) ?: "").toString().replace('\n', ' '), body, 560f, TextUtils.TruncateAt.END).toString(), 120f, y + 67f, body)
            val (t, h) = Bar.clock(context, i.postTime); c.drawText("$t $h".trim(), 690f, y + 34f, age)
        }
        for ((n, name) in listOf("phone", "camera").withIndex()) {
            val x = if (n == 0) 72f else 648f
            fill.color = if (pressed == n + 1) Look.FOCUS else 0x1FFFFFFF; c.drawCircle(x, 656f, 40f, fill)
            Look.icon(c, name, x, 656f, 36f, Color.WHITE)
        }
        Look.icon(c, "caret-up", 360f, 679f, 32f, Color.WHITE)
    }

    private companion object {
        /** From BlackBerry 10's own formulas (.drafts/parity/unlock.md); the light's place in parts of the screen. */
        const val SUNRISE = """
uniform shader source;
uniform float2 light; uniform float2 size; uniform float strength;
half4 main(float2 p) {
    float2 at = p / size;
    float lifted = clamp((1.0 - light.y - 0.125) / 0.875, 0.0, 1.0);
    float front = light.y + 0.5 + 0.5 * cos(3.14159265 * lifted);
    float across = 0.5 + (at.x - light.x) * 0.45 * (1.0 - abs(light.x - 0.5));
    float down = clamp((at.y - front) * 3.0, 0.015, 0.985);
    float kept = 0.5 + 0.5 * cos(3.14159265 * clamp(2.0 * down + sin(3.14159265 * across) - 1.0, 0.0, 1.0));
    return half4((source.eval(p) * kept + half4(0.0, 0.0, 0.0, 0.4 * (1.0 - kept))) * strength);
}"""
    }
}
