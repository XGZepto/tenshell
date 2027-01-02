package dev.tenshell.system

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.SystemClock
import android.provider.MediaStore
import android.telephony.TelephonyManager
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import dev.tenshell.home.HomeActivity
import dev.tenshell.ui.Look
import dev.tenshell.ui.early
import dev.tenshell.ui.loud
import kotlin.math.abs

/**
 * The lock screen, on top of Android's lock and PIN pad. A swipe up clears it with a dome of light,
 * showing the app or the password page. All sizes and timings match BlackBerry 10.
 */
class Cover(context: Context, private val status: Status) : FrameLayout(context) {
    private val guard = context.getSystemService(KeyguardManager::class.java)
    private val shader = RuntimeShader(SUNRISE)
    private val pad: Pad = Pad(context, { kind, word -> if (kind == Pad.OTHER) aside() else { if (kind != Pad.NONE) removeCallbacks(lost); pass.told(word) } }, { pass.refused(it) }, { if (asking) taken() })
    private val pass: Pass = Pass(context, pad, { back() }, { help() })
    private val below = Below(context, status)
    private val face = Face(context)
    private val hint = Hint(context)
    private val top = Top(context)
    private val bedside = Bedside(context) { on, light -> window.stay(on, light) }
    private val window: Overlay

    val up get() = visibility == VISIBLE
    /** True while the password page is shown or opening. */
    private var asking = false
    /** True with no password, after Android has been asked to unlock. */
    private var leaving = false
    /** True when Android's own lock is used, for a pattern or a missing PIN pad, until the screen turns off. */
    private var shape = false
    private val lost = Runnable { Log.w(TAG, "no pad"); aside() }
    private fun aside() { removeCallbacks(lost); up(false); shape = true }

    private val ticks = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Keys.END) { if (up && asking && !opened) back(); return }
            if (i.action == Intent.ACTION_SCREEN_OFF) { rest(); if (guard.isKeyguardLocked) up(true) }
            if (up) { face.look(); top.look(); face.invalidate(); top.invalidate(); if (i.action == Intent.ACTION_SCREEN_ON) below.look() }
        }
    }

    /**
     * One row of Android's PIN pad must stay uncovered, or its keys can't be pressed. The cover ends
     * one row early and this view, which takes no touch, draws the background there.
     */
    private val edge = object : View(context) { override fun onDraw(c: Canvas) { c.translate(0f, -719f); pass.ground(c) } }
    private val brink = Overlay(context, edge, "TenShellEdge", 1, touch = false).apply { top = 719 }
    private fun brink(on: Boolean) { edge.visibility = if (on) VISIBLE else GONE; window.tall = if (on) 719 else 720 }

    init {
        visibility = GONE; isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false; descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        bedside.alarms = { bedside.end(false); open(page = Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        for (v in listOf(below, pass, face, top, hint, bedside)) addView(v, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pass.visibility = GONE; below.visibility = INVISIBLE; edge.visibility = GONE
        window = Overlay(context, this, "TenShellCover", WindowManager.LayoutParams.MATCH_PARENT, touch = true)
        context.registerReceiver(ticks, IntentFilter().apply { addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON); addAction(Keys.END) }, Context.RECEIVER_NOT_EXPORTED)
        if (guard.isKeyguardLocked) up(true)
    }

    fun close() { context.unregisterReceiver(ticks); move?.cancel(); window.close(); brink.close() }
    fun notes() = face.notes()
    /** Redraws the top row when the battery or a radio changes. */
    fun changed() = top.invalidate()
    fun played() = face.invalidate()

    /** Resets everything to the plain lock screen. */
    private fun rest() {
        animate().cancel(); alpha = 1f; removeCallbacks(lost); removeCallbacks(off); fading?.cancel(); fading = null; gone = 0L; move?.cancel(); move = null; asking = false; brink(false); leaving = false; opened = false; below.visibility = INVISIBLE; pass.alpha = 1f; shape = false; dragging = false; reach = 0f; top.normal = false; top.alpha = 1f
        face.rest(); hint.rest(); bedside.rest(); pass.page = 0f; pass.visibility = GONE; pass.fresh(); face.visibility = VISIBLE; rise(0f)
        // The cover gives up key focus while it unlocks. Take it back if the phone locks again before the cover is gone.
        if (up) window.keys = true
    }

    /** SystemUI reports if the lock is shown, covered by a call, alarm or camera, or asking for the PIN. */
    fun lock(showing: Boolean, covered: Boolean, pin: Boolean) {
        when {
            !showing -> {
                if (gone == 0L) gone = SystemClock.uptimeMillis()
                if (asking) taken() else if (!leaving) open(0)
                leaving = false
            }
            // The bedside clock shows a ringing alarm itself, so it waits before making way for another window.
            covered -> if (bed && dev.tenshell.phone.Lines.ringing == null && !dev.tenshell.phone.CallActivity.front) { removeCallbacks(other); if (bedside.ringing == null) postDelayed(other, 700) } else up(false)
            shape -> {}
            !leaving && !opened -> { removeCallbacks(other); up(true); if (pin && asking) pad.look() }
        }
    }

    // ---- Hiding Android's unlock animation

    /** The time Android's lock went away. */
    private var gone = 0L
    /** True once unlocking is accepted and the cover waits for the screen below. */
    private var opened = false; private var openedAt = 0L
    private var fading: ValueAnimator? = null
    private val off: Runnable = Runnable { settle() }
    /** Removes the cover once the screen below has settled. */
    private fun settle() {
        removeCallbacks(off)
        // Android is still locked, for example for a SIM PIN, so go back to the lock screen.
        if (gone == 0L && guard.isKeyguardLocked && SystemClock.uptimeMillis() - openedAt > 3000) { rest(); return }
        val left = if (gone == 0L) if (guard.isKeyguardLocked) 40L else 0L else gone + STILL - SystemClock.uptimeMillis()
        if (left > 0) { postDelayed(off, left); return }
        if (below.blank && below.visibility == VISIBLE && alpha == 1f) { animate().alpha(0f).setDuration(150).withEndAction { if (opened) up(false); alpha = 1f; top.alpha = 1f }.start(); first = false; return }
        up(false); top.alpha = 1f; first = false
    }
    /** After the right password, the page fades out over 250 ms, as on BlackBerry. */
    private fun taken() {
        if (opened) return
        val made = HomeActivity.view?.isAttachedToWindow == true
        if (first && !made) { open(0); return }
        opened = true; openedAt = SystemClock.uptimeMillis(); brink(false); removeCallbacks(lost); move?.end(); window.keys = false; pass.done()
        below.ready(plain); below.visibility = VISIBLE; top.visibility = INVISIBLE; face.visibility = GONE
        fading = ValueAnimator.ofFloat(1f, 0f).apply {
            duration = 250; interpolator = LinearInterpolator(); addUpdateListener { pass.alpha = it.animatedValue as Float }
            addListener(object : AnimatorListenerAdapter() { override fun onAnimationEnd(a: Animator) { if (opened) settle() } }); start()
        }
    }
    /** True when a new page will open, so no picture of the previous screen is shown. */
    private var plain = false

    private val other = Runnable { if (bedside.ringing == null) up(false) }
    private var first = !context.getSystemService(android.os.UserManager::class.java).isUserUnlocked
    /** After a restart, the cover stays until home has been created. */
    private fun open(n: Int) {
        val made = HomeActivity.view?.isAttachedToWindow == true
        if (first && up && !made && n < 60) postDelayed({ if (!guard.isKeyguardLocked) open(n + 1) }, 50)
        else if (up && n > 0) postDelayed({ if (!guard.isKeyguardLocked) up(false) }, 150) else { up(false); first = false }
    }

    private fun up(on: Boolean) {
        if (on == up) { if (on && !opened) window.keys = true; return }
        if (on) { rest(); top.visibility = VISIBLE; below.look(); postDelayed({ if (up) below.look() }, 900) } else { removeCallbacks(lost); removeCallbacks(other); removeCallbacks(off); opened = false; bedside.rest() }
        visibility = if (on) VISIBLE else GONE
        window.keys = on
        if (on) { face.notes(); face.look(); top.look() }
    }

    // ---- Light animation

    private var lightX = .5f
    private var lift = 0f
    private var move: ValueAnimator? = null

    private fun rise(to: Float) {
        lift = to; top.light = 1 - to
        if (to <= 0f) { face.setRenderEffect(null); return }
        // Near the top, the rest of the lock screen and the shade below fade out.
        val s = ((1 - to - .146f) / .18f).coerceIn(0f, 1f)
        shader.setFloatUniform("light", lightX, 1 - to); shader.setFloatUniform("high", s * s * (3 - 2 * s)); shader.setFloatUniform("size", width.toFloat(), height.toFloat())
        face.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "source"))
    }

    private var reach = 0f
    private var fingerY = 720f

    private fun follow(x: Float, y: Float) {
        lightX = x / 720f; fingerY = y
        if (reach == 0f && move == null) move = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 300; interpolator = DecelerateInterpolator()
            addUpdateListener { reach = it.animatedValue as Float; rise(ahead() * reach) }
            start()
        } else rise(ahead() * reach)
    }
    /** The light stays 200 px above the finger. */
    private fun ahead() = (1 - (fingerY - 200f) / 720f).coerceIn(0f, 1f)

    private fun end(open: Boolean, then: PendingIntent? = null, page: Intent? = null) {
        move?.cancel(); val from = lift
        if (open && guard.isDeviceLocked) { asking = true; plain = then != null || page != null; brink(true) /* Leaves one row of Android's PIN pad uncovered. */; pass.fresh(); pass.visibility = VISIBLE; ask(then, page); pad.look() /* Android's pad may already be open and send nothing by itself. */; top.normal = true; postDelayed(lost, 4000) }
        move = ValueAnimator.ofFloat(from, if (open) 1f else 0f).apply {
            duration = if (open) 300 else 200; interpolator = LinearInterpolator()
            addUpdateListener { rise(it.animatedValue as Float); if (open && !asking) top.alpha = 1 - it.animatedFraction }
            addListener(object : AnimatorListenerAdapter() {
                private var stopped = false
                override fun onAnimationCancel(a: Animator) { stopped = true }
                override fun onAnimationEnd(a: Animator) {
                    if (stopped) return
                    move = null; reach = 0f
                    if (!open) { pass.visibility = GONE; return }
                    if (!asking) { opened = true; openedAt = SystemClock.uptimeMillis(); leaving = false; window.keys = false; settle(); return }
                    face.visibility = GONE
                    move = ValueAnimator.ofFloat(0f, 1f).apply { duration = 100; addUpdateListener { pass.page = it.animatedValue as Float }; start() }
                }
            })
            start()
        }
    }

    private fun ask(then: PendingIntent? = null, page: Intent? = null) {
        if (!guard.isDeviceLocked) leaving = true
        try { Unlock.ask(context, then, page) } catch (e: Exception) { Log.w(TAG, "unlock: $e") }
    }
    private fun open(then: PendingIntent? = null, page: Intent? = null, atOnce: Boolean = false) {
        hint.rest(); lightX = .5f
        if (!guard.isDeviceLocked) uncover(then, page)
        end(true, then, page)
        if (atOnce && asking) move?.end()
    }

    /** With no password, unlocks Android at once behind the picture of the screen below. */
    private fun uncover(then: PendingIntent? = null, page: Intent? = null) {
        below.ready(then != null || page != null); below.visibility = VISIBLE
        if (!leaving) ask(then, page)
    }

    /** Returns from the password page to the lock screen without animation. */
    private fun back() { rest(); face.invalidate() }
    private fun help() { try { context.startActivity(Intent("com.android.phone.EmergencyDialer.DIAL").setPackage("com.android.phone").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Go.plain()) } catch (e: Exception) { Log.w(TAG, "emergency: $e") } }

    // ---- Touch

    private var x0 = 0f; private var y0 = 0f; private var dragging = false; private var dark = false; private var still = true

    override fun onInterceptTouchEvent(e: MotionEvent) = true
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) dark = bedside.on
        if (dark) return night(e)
        if (bedside.edge > 0f) return true
        if (opened) return true
        if (asking) return if (pass.page >= 1f) pass.onTouchEvent(e) else true
        val x = e.x; val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = x; y0 = y; dragging = false; still = true; face.at = Face.NONE; if (face.shown == null && x > 590f && y > 600f) hold(true) }
            MotionEvent.ACTION_MOVE -> {
                if (still && (abs(x - x0) > 16f || abs(y - y0) > 16f)) { still = false; hold(false) }
                // A swipe up from the lowest quarter unlocks.
                if (!dragging && y0 > 540f && y0 - y > 24f && y < 690f) {
                    dragging = true; reach = 0f; move?.cancel(); move = null; hint.rest()
                    if (guard.isDeviceLocked) pass.visibility = VISIBLE else uncover()
                }
                if (dragging) follow(x, y)
            }
            MotionEvent.ACTION_UP -> when {
                dragging -> { dragging = false; end(y < 360f) }
                still -> { val held = face.holding; hold(false); if (held) hint.show() else tap(x, y) }
                else -> bedside.peek()
            }
            MotionEvent.ACTION_CANCEL -> { hold(false); if (dragging) end(false); dragging = false }
        }
        return true
    }

    /** The bedside clock as something a finger can pull down from the top, or null if not allowed. */
    fun night(): Drawn? = if (asking || dragging || bedside.on || face.shown != null) null else tab
    private val tab = object : Drawn {
        private var at = 0f
        override fun pull(y: Float) { hint.rest(); at = y; bedside.pull(y) }
        override fun letGo(speed: Float) = bedside.end(at > 360f)
    }

    /** True when the bedside clock covers the screen. */
    val bed get() = up && bedside.on
    fun ring(name: String?) { bedside.ringing = name }

    /** Touches on the bedside clock. A touch lights it and a swipe up from the bottom closes it. */
    private fun night(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; dragging = false; if (!bedside.touched()) bedside.press(x0, y0) }
            MotionEvent.ACTION_MOVE -> if (y0 > 540f && y0 - e.y > 16f) { dragging = true; bedside.press(0f, 0f); bedside.lift(y0 - e.y) }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val done = e.actionMasked == MotionEvent.ACTION_UP
                if (dragging) bedside.end(!done || e.y > 360f) else bedside.release(e.x, e.y, done)
                dragging = false
            }
        }
        return true
    }

    private val camera = Runnable {
        face.hold(false); still = false
        // The secure camera opens over the lock screen without unlocking.
        try { context.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Go.plain()) } catch (e: Exception) { Log.w(TAG, "camera: $e") }
    }
    private fun hold(on: Boolean) {
        removeCallbacks(camera)
        if (on) { hint.rest(); face.hold(true); postDelayed(camera, Face.FULL) } else if (face.holding) face.hold(false)
    }

    private fun tap(x: Float, y: Float) {
        face.playAt(x, y)?.let { face.play(it); return }
        face.iconAt(x, y)?.let { face.open(it.takeIf { g -> g.name != face.shown?.name }); return }
        val m = face.messageAt(x, y)
        if (m != null) { if (face.asked == m.key) open(then = m.notification.contentIntent) else face.ask(m); return }
        if (face.shown != null) return face.open(null)
        hint.show()
    }

    // ---- Keys

    private var armed = 0L

    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun onKeyUp(code: Int, e: KeyEvent): Boolean { if (loud(code)) return false; if (face.holding && code == KeyEvent.KEYCODE_DPAD_CENTER) { hold(false); hint.show() }; return true }
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (loud(code)) return false
        if (bedside.on) {
            if (e.repeatCount == 0 && !bedside.touched()) when (code) {
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_ENDCALL -> bedside.end(false)
                KeyEvent.KEYCODE_DPAD_UP -> bedside.step(-1); KeyEvent.KEYCODE_DPAD_DOWN -> bedside.step(1)
                KeyEvent.KEYCODE_DPAD_CENTER -> bedside.click()
            }
            return true
        }
        // Digits typed while the page is still opening are kept.
        if (asking) return pass.key(code, e)
        if (guard.isDeviceLocked && pass.figure(code, e)) { open(atOnce = true); return pass.key(code, e) }
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> face.step(0, -1); KeyEvent.KEYCODE_DPAD_DOWN -> face.step(0, 1); KeyEvent.KEYCODE_DPAD_LEFT -> face.step(-1, 0); KeyEvent.KEYCODE_DPAD_RIGHT -> face.step(1, 0)
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ENDCALL -> { face.at = Face.NONE; face.open(null) }
            KeyEvent.KEYCODE_U -> { armed = e.eventTime; hint.rest() }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> if (e.repeatCount == 0) press(code, e)
            else -> if (e.isPrintingKey && e.repeatCount == 0) hint.show()
        }
        return true
    }

    private fun press(code: Int, e: KeyEvent) {
        val at = face.at
        when {
            code == KeyEvent.KEYCODE_ENTER && e.eventTime - armed < 5000 -> open(atOnce = true)
            at == Face.CAMERA -> if (code == KeyEvent.KEYCODE_DPAD_CENTER) hold(true)
            at >= 200 -> face.play(at - 200)
            at >= 100 -> face.shown?.items?.getOrNull(at - 100)?.let { if (face.asked == it.key) open(then = it.notification.contentIntent) else face.ask(it) }
            at >= 0 -> face.groups.getOrNull(at)?.let { g -> if (g.name == face.shown?.name) face.open(null) else { face.open(g); face.at = 100 } }
            else -> hint.show()
        }
    }

    // ---- Top row, not affected by the light animation

    private inner class Top(context: Context) : View(context) {
        var light = 1f
            set(v) { field = v; invalidate() }
        /** True on the password page, which shows the normal status bar. */
        var normal = false
        private val level = Look.text(30f, Look.regular, Face.WHITE); private val sign = Look.text(20f, Look.regular, Face.WHITE)
        private val who = Look.text(30f, Look.regular, Face.WHITE, Paint.Align.RIGHT)
        private var name = ""

        fun look() {
            val t = context.getSystemService(TelephonyManager::class.java)
            name = if (status.airplane) "" else if (!status.sim) "No SIM card" else t.networkOperatorName.orEmpty().ifEmpty { "No service" }
        }

        override fun onDraw(c: Canvas) {
            if (normal) { Bar.draw(c, context, status); return }
            val shown = 1 - .7f * face.dimmed; val k = ((light - .2f) / .46f).coerceIn(0f, 1f) * shown * 255
            val n = if (shown < 1f) c.saveLayerAlpha(0f, 0f, 720f, 40f, (shown * 255).toInt()) else c.save(); Bar.draw(c, context, status, locked = true); c.restoreToCount(n)
            level.alpha = k.toInt(); sign.alpha = level.alpha; who.alpha = level.alpha
            val t = "${status.level}"; c.drawText(t, 9f, 60f, level); c.drawText("%", 9f + level.measureText(t), 60f, sign)
            c.drawText(Look.short(name, who, 440f).toString(), 712f, 60f, who)
        }
    }
    init { face.dims = { top.invalidate() } }

    private companion object {
        /** The wait after Android's lock is gone, for home or the app to appear. */
        const val STILL = 450L
        /** Measured on BlackBerry 10. The light position is a fraction of the screen. */
        const val SUNRISE = """
uniform shader source;
uniform float2 light; uniform float2 size; uniform float high;
half4 main(float2 p) {
    float2 at = p / size;
    float front = light.y - 0.019;
    float across = 0.5 + (at.x - light.x) * 0.45 * (1.0 - abs(light.x - 0.5));
    float down = clamp((at.y - front) * 3.0, 0.015, 0.985);
    float kept = 0.5 + 0.5 * cos(3.14159265 * clamp(2.0 * down + sin(3.14159265 * across) - 1.0, 0.0, 1.0));
    kept *= pow(high, 1.75);
    return half4(source.eval(p) * kept + half4(0.0, 0.0, 0.0, 0.4 * high * (1.0 - kept)));
}"""
    }
}
