package dev.tenshell.system

import android.accessibilityservice.AccessibilityService
import android.content.res.Resources
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * The BlackBerry key opens the menu of the app in front. Apps that know a menu key get it;
 * for the rest we press their own menu button. In a process of its own: every key passes here,
 * and none may wait for home to draw.
 */
class Keys : AccessibilityService() {
    private var button: AccessibilityNodeInfo? = null
    private val more by lazy {
        val id = Resources.getSystem().getIdentifier("action_menu_overflow_description", "string", "android")
        if (id != 0) getString(id) else "More options"
    }

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_MENU) return false
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (e.repeatCount == 0) button = try { menuButton() } catch (x: RuntimeException) { null }
            return button != null
        }
        val b = button ?: return false
        button = null
        if (!e.isCanceled) Log.i(TAG, "menu: ${b.performAction(AccessibilityNodeInfo.ACTION_CLICK)}")
        return true
    }

    private fun menuButton(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        if (root.packageName == packageName) return null
        return root.findAccessibilityNodeInfosByText(more).firstOrNull { it.contentDescription?.toString().equals(more, true) && it.isVisibleToUser && it.isEnabled }
            ?.let { n -> generateSequence(n) { it.parent }.firstOrNull { it.isClickable } }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {}
    override fun onInterrupt() {}
}
