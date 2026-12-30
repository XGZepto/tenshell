package dev.tenshell.system

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log

/** SystemUI's side door to us: through it we hold the bottom edge and the app in front. */
class ShellService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var edge: BottomEdge? = null
    private var home: ToHome? = null

    private val proxy = object : LauncherProxy() {
        override fun connected(recents: RecentTasks?, transitions: IBinder?) {
            main.post {
                Log.i(TAG, "connected, recents=${recents != null} transitions=${transitions != null}")
                home?.close()
                home = transitions?.let { ToHome(this@ShellService, it) }
                edge?.close()
                edge = recents?.let { BottomEdge(this@ShellService, it) }
            }
        }

        override fun recentsKey() { main.post { startActivity(homeIntent(this@ShellService)) } }
    }

    override fun onBind(intent: Intent): IBinder = proxy

    override fun onUnbind(intent: Intent): Boolean { edge?.close(); edge = null; home?.close(); home = null; return false }
}
