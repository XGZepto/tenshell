package dev.tenshell.system

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Binder
import android.os.PowerManager
import android.os.ServiceManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.android.internal.os.TransferPipe
import dev.tenshell.ui.Look
import dev.tenshell.ui.back
import dev.tenshell.ui.early
import dev.tenshell.ui.loud

/** Counts down to power off while the power or End key is held. On release it shows Cancel, Lock and Restart. */
class PowerMenu(context: Context) : View(context) {
    private val window: Overlay
    private var held = false
    private var count = 3
    private var lit = -1
    private var down = -1

    init {
        visibility = GONE; isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false
        window = Overlay(context, this, "TenShellPower", WindowManager.LayoutParams.MATCH_PARENT, touch = true)
    }

    fun close() { removeCallbacks(tick); window.close() }

    fun show() {
        if (visibility == VISIBLE) return
        held = true; count = 3; lit = -1; down = -1
        visibility = VISIBLE; window.keys = true; alpha = 0f; animate().alpha(1f).setDuration(200)
        postDelayed(tick, 1000); watch()
    }

    /** Hides the menu for a call or alarm, unless a key is still held. */
    fun aside() { if (visibility == VISIBLE && !keyDown()) hide() }
    private fun hide() { held = false; removeCallbacks(tick); window.keys = false; animate().alpha(0f).setDuration(200).withEndAction { visibility = GONE } }

    private val tick = object : Runnable {
        override fun run() {
            if (!held) return
            if (--count > 0) { invalidate(); postDelayed(this, 1000); return }
            // Check again that the key is still down before shutting down.
            AppLift.work.execute { val down = keyDown(); post { if (down && held) { hide(); power { it.shutdown(false, "tenshell", false) } } else let() } }
        }
    }

    private fun let() { held = false; removeCallbacks(tick); invalidate() }

    /** Android has no release event for the power key, so poll the input service's list of pressed keys. */
    private fun watch() {
        if (!held) return
        AppLift.work.execute { val down = keyDown(); post { if (!down) let() else if (held) postDelayed(::watch, 80) } }
    }

    /** True if Android is opening its power menu. The input service lists it just before the window appears. */
    fun asked(): Boolean = try {
        val end = SystemClock.uptimeMillis() + 500; var found = false
        while (!found && SystemClock.uptimeMillis() < end) { found = String(TransferPipe.dumpAsync(ServiceManager.getService("input"))).contains(" GlobalActionsDialogLite"); if (!found) SystemClock.sleep(8) }
        found
    } catch (e: Exception) { Log.w(TAG, "windows: $e"); false }

    private fun keyDown(): Boolean = try {
        String(TransferPipe.dumpAsync(ServiceManager.getService("input"))).lineSequence().any { it.contains("KeyDowns:") && !it.contains("KeyDowns: 0") }
    } catch (e: Exception) { Log.w(TAG, "keys: $e"); false }

    private fun power(act: (PowerManager) -> Unit) = AppLift.work.execute { try { act(context.getSystemService(PowerManager::class.java)) } catch (e: Exception) { Log.w(TAG, "power: $e") } }

    private fun choose(n: Int) {
        hide()
        if (n == 1) context.sendBroadcast(Intent(Keys.LOCK).setPackage(context.packageName)) else if (n == 2) power { it.reboot(null) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { down = if (held || e.y < 520f) -1 else (0..2).firstOrNull { e.x in left(it) - 20f..left(it) + 118f } ?: -1; invalidate() }
            MotionEvent.ACTION_UP -> { val d = down; down = -1; invalidate(); if (d >= 0 && e.y > 500f && e.x in left(d) - 20f..left(d) + 118f) choose(d) }
            MotionEvent.ACTION_CANCEL -> { down = -1; invalidate() }
        }
        return true
    }

    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun dispatchKeyEvent(e: KeyEvent) = back(e) { hide() } || super.dispatchKeyEvent(e)
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (loud(code)) return false
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> lit = if (lit < 0) 0 else maxOf(0, lit - 1)
            KeyEvent.KEYCODE_DPAD_RIGHT -> lit = if (lit < 0) 0 else minOf(2, lit + 1)
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> if (lit >= 0 && e.repeatCount == 0) choose(lit)
        }
        invalidate(); return true
    }

    private fun left(n: Int) = 106f + n * 204f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f; color = 0x29FFFFFF }
    private val words = Look.text(53f, Look.regular, Color.WHITE, Paint.Align.CENTER)
    private val name = Look.text(33f, Look.regular, Color.WHITE, Paint.Align.CENTER)
    private val box = RectF()

    override fun onDraw(c: Canvas) {
        c.drawColor(0xE6000000.toInt())
        if (held) { c.drawText("Turning off in", 360f, 312f, words); c.drawText("$count", 360f, 378f, words); return }
        for ((n, t) in listOf("Hold the Power", "button to turn off", "your device").withIndex()) c.drawText(t, 360f, 212f + n * 66f, words)
        for ((n, t) in listOf("Cancel", "Lock", "Restart").withIndex()) {
            val x = left(n); val on = down == n || lit == n
            box.set(x, 520f, x + 98f, 618f)
            fill.color = if (!on) 0x0AFFFFFF else if (n == 2) 0xFFD60000.toInt() else 0xFF00A8DF.toInt()
            c.drawRoundRect(box, 10f, 10f, fill); c.drawRoundRect(box, 10f, 10f, line)
            Look.icon(c, listOf("prohibit", "lock", "arrow-counter-clockwise")[n], x + 49f, 569f, 68f, 0xFFDADADA.toInt())
            c.drawText(t, x + 49f, 668f, name)
        }
    }
}
