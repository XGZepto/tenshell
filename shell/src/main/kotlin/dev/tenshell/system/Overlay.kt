package dev.tenshell.system

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** A shell window above apps, Android's status bar and the lock screen. With [outside] it is told of touches beside it. With [below] it is under our status bar. */
class Overlay(context: Context, private val view: View, name: String, height: Int, private val touch: Boolean, private val outside: Boolean = false, below: Boolean = false) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT, height, if (below) WindowManager.LayoutParams.TYPE_STATUS_BAR_ADDITIONAL else WindowManager.LayoutParams.TYPE_STATUS_BAR_SUB_PANEL, still(touch), PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP; title = name; packageName = context.packageName
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        privateFlags = privateFlags or WindowManager.LayoutParams.PRIVATE_FLAG_TRUSTED_OVERLAY
        setFitInsetsTypes(0); receiveInsetsIgnoringZOrder = true
    }

    init { windows.addView(view, params) }

    /** Whether the window takes key focus or leaves keys to the app. */
    var keys = false
        set(on) {
            if (field == on) return
            field = on
            params.flags = if (on) params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv() or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL else still(touch)
            windows.updateViewLayout(view, params)
            if (on) view.requestFocus()
        }

    /** The window's top position and height. */
    var top = 0
        set(y) { field = y; params.y = y; windows.updateViewLayout(view, params) }
    var tall = height
        set(h) { if (field != h) { field = h; params.height = h; windows.updateViewLayout(view, params) } }

    /** Keeps the screen on, at brightness [light] if it is not negative. */
    fun stay(on: Boolean, light: Float = -1f) {
        params.flags = if (on) params.flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else params.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON.inv()
        params.screenBrightness = light; windows.updateViewLayout(view, params)
    }

    fun close() = windows.removeViewImmediate(view)

    private fun still(touch: Boolean) = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
        (if (touch) 0 else WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) or (if (outside) WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH else 0)
}
