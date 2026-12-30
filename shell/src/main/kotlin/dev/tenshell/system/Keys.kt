package dev.tenshell.system

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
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

    // Only an accessibility service may put the screen to sleep, or press the keys of Android's PIN pad.
    private val asked = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { when (i.action) { LOCK -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); PAD -> i.getParcelableExtra("to", android.os.Messenger::class.java)?.let { pad.look(it) }; else -> { band = i.getBooleanExtra("up", false); Log.i(TAG, "band $band") } } } }
    private val pad by lazy { PadKeys(this) }
    /** A message stands over the app: the key goes to it. */
    private var band = false; private var mine = false
    override fun onServiceConnected() = registerReceiver(asked, IntentFilter(LOCK).apply { addAction(BAND_UP); addAction(PAD) }, RECEIVER_NOT_EXPORTED).let {}
    override fun onUnbind(i: Intent): Boolean { try { unregisterReceiver(asked) } catch (e: IllegalArgumentException) {}; pad.close(); return false }

    override fun onKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_MENU) return false
        if (band && e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) { mine = true; sendBroadcast(Intent(BAND).setPackage(packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)) }
        if (mine) { if (e.action == KeyEvent.ACTION_UP) mine = false; return true }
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

    companion object { const val LOCK = "dev.tenshell.LOCK"; const val PAD = "dev.tenshell.PAD"; const val BAND = "dev.tenshell.BAND"; const val BAND_UP = "dev.tenshell.BAND_UP" }
}
