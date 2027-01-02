package dev.tenshell.system

import android.app.Service
import android.app.StatusBarManager
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import dev.tenshell.phone.Lines
import dev.tenshell.ui.Look

/** The service SystemUI binds to. It runs the edge gestures, app animations, status bar and lock screen. */
class ShellService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var edge: BottomEdge? = null
    private var top: TopEdge? = null
    private var side: CardEdge? = null
    private var moves: Moves? = null
    private var status: Status? = null

    private val proxy = object : LauncherProxy() {
        override fun connected(recents: RecentTasks?, transitions: IBinder?) {
            main.post {
                Log.i(TAG, "connected, recents=${recents != null} transitions=${transitions != null}")
                moves?.close()
                moves = transitions?.let { Moves(this@ShellService, it) }
                edge?.close()
                edge = recents?.let { BottomEdge(this@ShellService, it) }
                side?.close(); side = recents?.let { CardEdge(this@ShellService, it) }
                dress(); volume?.take()
            }
        }

        override fun recentsKey() { main.post { startActivity(homeIntent(this@ShellService)) } }
        override fun lock(showing: Boolean, covered: Boolean, pin: Boolean) { main.post { cover?.lock(showing, covered, pin); reminder?.look() } }
        private var android = false
        override fun powerMenu(shown: Boolean) {
            if (shown == android) return
            android = shown
            // Android reports this for all its dialogs. Ours replaces only the power menu, which is then closed.
            if (shown) AppLift.work.execute {
                if (power?.asked() == true) main.post { power?.show(); sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS).putExtra("reason", "power")) }
            }
        }
    }

    /** Creates our status bar, Quick Settings, lock screen and menus, and disables Android's bar and shade. */
    private fun dress() {
        if (status != null) return
        Look.load(this)
        val s = Status(this) { bar?.invalidate(); sheet?.takeIf { it.isShown }?.invalidate(); cover?.takeIf { it.up }?.changed() }
        status = s
        playing = Playing(this).also { it.heard += tunes }
        bar = Bar(this, s); sheet = Sheet(this, s); cover = Cover(this, s); preview = Preview(this); reminder = Reminder(this).also { it.look() }; volume = Volume(this, playing!!); power = PowerMenu(this); Lamp.open(this)
        Lines.heard += calls
        top = TopEdge({ dev.tenshell.home.HomeActivity.view?.takeIf { dev.tenshell.home.HomeActivity.inFront && it.scrolled && cover?.up != true }?.drawnBack }) { if (volume?.visibility == android.view.View.VISIBLE) null else cover?.takeIf { it.up }.let { if (it != null) it.night() else sheet?.takeIf { s -> !s.open } } }
        getSystemService(StatusBarManager::class.java).disable(
            StatusBarManager.DISABLE_EXPAND or StatusBarManager.DISABLE_CLOCK or StatusBarManager.DISABLE_SYSTEM_INFO or StatusBarManager.DISABLE_NOTIFICATION_ICONS or StatusBarManager.DISABLE_ONGOING_CALL_CHIP,
        )
    }

    private val tunes: () -> Unit = { cover?.takeIf { it.up }?.played() }
    private var busy = false
    private val calls: () -> Unit = { bar?.invalidate(); val now = Lines.ringing != null || dev.tenshell.phone.CallActivity.front; if (now != busy) { busy = now; reminder?.look() } }

    private fun undress() {
        Lines.heard -= calls
        top?.close(); bar?.close(); sheet?.close(); cover?.close(); power?.close(); preview?.close(); volume?.close(); playing?.close(); reminder?.close(); Lamp.close(this); status?.close()
        top = null; bar = null; sheet = null; cover = null; power = null; preview = null; volume = null; playing = null; reminder = null; status = null
    }

    override fun onBind(intent: Intent): IBinder { keysOn(); return proxy }

    /** Turns our accessibility service back on, because the BlackBerry key and PIN pad depend on it. */
    private fun keysOn() = try {
        val ours = android.content.ComponentName(this, Keys::class.java).flattenToString(); val k = android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val on = android.provider.Settings.Secure.getString(contentResolver, k).orEmpty().split(':').filter { it.isNotEmpty() }
        if (on.none { android.content.ComponentName.unflattenFromString(it)?.className == Keys::class.java.name }) {
            android.provider.Settings.Secure.putString(contentResolver, k, (on + ours).joinToString(":")); android.util.Log.i(TAG, "keys: on again")
        }
        android.provider.Settings.Secure.putInt(contentResolver, android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 1); Unit
    } catch (e: SecurityException) { android.util.Log.w(TAG, "keys: $e"); Unit }

    override fun onUnbind(intent: Intent): Boolean { edge?.close(); edge = null; side?.close(); side = null; moves?.close(); moves = null; undress(); return false }

    companion object {
        var bar: Bar? = null; private set
        var sheet: Sheet? = null; private set
        var cover: Cover? = null; private set
        var preview: Preview? = null; private set
        var reminder: Reminder? = null; private set
        var playing: Playing? = null; private set
        var volume: Volume? = null; private set
        var power: PowerMenu? = null; private set
    }
}
