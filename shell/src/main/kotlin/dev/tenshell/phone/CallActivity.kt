package dev.tenshell.phone

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.window.OnBackInvokedDispatcher
import dev.tenshell.people.Book
import dev.tenshell.system.Go
import dev.tenshell.system.Unlock
import dev.tenshell.ui.Look

/** The call screen, shown over everything while ringing, including the lock screen. */
class CallActivity : Activity() {
    private lateinit var view: CallView
    private val heard: () -> Unit = { look() }
    private val named: () -> Unit = { view.look() }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        setShowWhenLocked(true); setTurnScreenOn(true)
        window.setDecorFitsSystemWindows(false); Look.load(this)
        view = CallView(this); setContentView(view); view.requestFocus()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY) { back() }
        // Transparent only at first, so Android shows no icon screen. Afterwards the app below may pause.
        view.postDelayed({ if (!isDestroyed) setTranslucent(false) }, 500)
        Lines.heard += heard; Book.of(this).changed += named; look()
    }
    override fun onDestroy() { super.onDestroy(); Lines.heard -= heard; Book.of(this).changed -= named }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); look() }
    override fun onConfigurationChanged(c: android.content.res.Configuration) { super.onConfigurationChanged(c); view.look() }

    private fun look() {
        if (!Lines.any && Lines.last == null) { if (!isFinishing) finishAndRemoveTask(); return }
        if (Lines.ringing != null) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        view.look()
    }

    override fun onResume() { super.onResume(); front = true; Lines.adding = false; Lines.told() }
    /** Tells other listeners that the call screen is no longer in front. */
    override fun onPause() { super.onPause(); front = false; view.still(); Lines.heard.toList().forEach { if (it !== heard) it() } }

    fun back() { if (!view.back() && Lines.ringing == null) moveTaskToBack(true) }
    val locked get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    /** Opens the Phone to add a call, asking for the PIN first if locked. */
    fun more() {
        val i = Intent(this, PhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        Lines.adding = true
        if (locked) Unlock.ask(this, page = i) else startActivity(i, Go.plain())
    }
    fun write(number: String) { startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).setPackage(packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Go.plain()) }

    override fun onKeyDown(code: Int, e: KeyEvent) = view.key(code, e) || super.onKeyDown(code, e)
    override fun onKeyUp(code: Int, e: KeyEvent) = view.key(code, e) || super.onKeyUp(code, e)

    companion object { var front = false; private set }
}
