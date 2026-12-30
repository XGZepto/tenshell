package dev.tenshell.system

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import dev.tenshell.R

/**
 * The red light while something waits. Android lets it blink for a notification that comes while the screen is off,
 * so there is one that does nothing else, put up as the screen goes dark.
 */
object Lamp {
    const val CHANNEL = "light"
    private var waits = false
    private var dark = false
    private val main = Handler(Looper.getMainLooper())
    private var watch: BroadcastReceiver? = null

    fun open(context: Context) {
        val m = context.getSystemService(NotificationManager::class.java); m.cancel(1)
        m.createNotificationChannel(NotificationChannel(CHANNEL, "Notification light", NotificationManager.IMPORTANCE_DEFAULT).apply { enableLights(true); lightColor = Color.RED; setSound(null, null); enableVibration(false); setShowBadge(false) })
        watch = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { dark = i.action == Intent.ACTION_SCREEN_OFF; main.removeCallbacksAndMessages(null); if (dark) main.postDelayed({ show(context) }, 800) else m.cancel(1) } }
        context.registerReceiver(watch, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) })
    }
    fun close(context: Context) { watch?.let(context::unregisterReceiver); watch = null }

    fun set(context: Context, yes: Boolean) { if (waits != yes) { waits = yes; if (dark) show(context) } }
    private fun show(context: Context) {
        val m = context.getSystemService(NotificationManager::class.java)
        if (waits) m.notify(1, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.text).setVisibility(Notification.VISIBILITY_SECRET).build()) else m.cancel(1)
    }
}
