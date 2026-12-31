package dev.tenshell.system

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.app.KeyguardManager
import android.app.SearchManager
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import dev.tenshell.kit.Tap
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * The BlackBerry key opens the menu of the app in front; held, the assistant. Apps that know a menu
 * key get it; for the rest see [AppMenu]. In a process of its own: every key passes here,
 * and none may wait for home to draw.
 */
class Keys : AccessibilityService() {
    // Only an accessibility service may put the screen to sleep, or press the keys of Android's PIN pad.
    private val asked = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { when (i.action) { LOCK -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); Intent.ACTION_SCREEN_OFF, Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> menu.close(); PAD -> i.getParcelableExtra("to", android.os.Messenger::class.java)?.let { pad.look(it) }; else -> { band = i.getBooleanExtra("up", false); Log.i(TAG, "band $band") } } } }
    private val pad by lazy { PadKeys(this) }
    /** A message stands over the app: the key goes to it. */
    private var band = false; private var mine = false
    override fun onServiceConnected() = registerReceiver(asked, IntentFilter(LOCK).apply { addAction(BAND_UP); addAction(PAD); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS) }, RECEIVER_NOT_EXPORTED).let {}
    override fun onUnbind(i: Intent): Boolean { try { unregisterReceiver(asked) } catch (e: IllegalArgumentException) {}; pad.close(); menu.end(); return false }

    private val main = Handler(Looper.getMainLooper())
    private val guard by lazy { getSystemService(KeyguardManager::class.java) }
    private val menu by lazy { AppMenu(this) }
    /** Held: the assistant, as BlackBerry's mute key has it. Whichever Android has been given. */
    private val hold = Runnable { if (!guard.isKeyguardLocked) { menu.close(); todo = null; Log.i(TAG, "assistant"); getSystemService(SearchManager::class.java).launchAssist(Bundle()) } }
    private var todo: (() -> Unit)? = null; private var taken = false; private var its = false
    /** An app with Android's old bar was given the key first, and nothing came of it. */
    private val late = Runnable { val t = todo; todo = null; if (windows.size <= stood) t?.invoke() }
    private var stood = 0
    /** Keys that went down on our menu come up on it. */
    private val down = HashSet<Int>()

    override fun onKeyEvent(e: KeyEvent): Boolean {
        val first = e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0; val up = e.action == KeyEvent.ACTION_UP
        if (e.keyCode != KeyEvent.KEYCODE_MENU) {
            if (up && down.remove(e.keyCode)) return true
            if (!menu.up || e.keyCode in LOUD) return false
            if (e.keyCode in LEAVE) { menu.close(); return false }
            if (!up) { down += e.keyCode; menu.key(e) }
            return true
        }
        if (band && first) { mine = true; sendBroadcast(Intent(BAND).setPackage(packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)) }
        if (mine) { if (up) mine = false; return true }
        if (first) {
            main.removeCallbacks(hold); main.postDelayed(hold, Tap.HOLD)
            val was = menu.up; menu.close()
            main.removeCallbacks(late); its = false; todo = null
            if (!was) try { app()?.let { a -> its = a.findAccessibilityNodeInfosByViewId("android:id/action_bar").isNotEmpty(); stood = windows.size; todo = menu.plan(a) } } catch (x: RuntimeException) { Log.w(TAG, "menu", x) }
            taken = was || todo != null && !its
        }
        if (up) {
            main.removeCallbacks(hold)
            val t = todo
            if (t == null || e.isCanceled || e.eventTime - e.downTime >= Tap.HOLD) todo = null
            else if (its) main.postDelayed(late, 250) else { todo = null; main.post(t) }
        }
        return taken
    }

    /** The page in front, unless it knows the key itself: ours do. A dialog has no menu. */
    private fun app(): AccessibilityNodeInfo? {
        val root = rootInActiveWindow ?: return null
        if (root.packageName == packageName || root.packageName == "com.android.systemui") return null
        val r = Rect().also(root::getBoundsInScreen)
        if (r.width() < 700 || r.height() < 600) return null
        return root
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) { menu.front(e.packageName) }
    override fun onInterrupt() {}

    companion object {
        private val LOUD = setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)
        private val LEAVE = setOf(KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_ENDCALL, KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_APP_SWITCH)
        const val LOCK = "dev.tenshell.LOCK"; const val PAD = "dev.tenshell.PAD"; const val BAND = "dev.tenshell.BAND"; const val BAND_UP = "dev.tenshell.BAND_UP"; const val END = "dev.tenshell.END" }
}
