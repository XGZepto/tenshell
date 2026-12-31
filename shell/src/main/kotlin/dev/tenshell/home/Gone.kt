package dev.tenshell.home

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller

/** An app deleted. Android asks first: only the store it came from may do without. */
object Gone {
    fun delete(c: Context, pkg: String, failed: () -> Unit) {
        val name = "dev.tenshell.GONE.$pkg"
        val answer = object : BroadcastReceiver() {
            override fun onReceive(x: Context, i: Intent) {
                val how = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                if (how == PackageInstaller.STATUS_PENDING_USER_ACTION) { i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }; return }
                c.unregisterReceiver(this)
                if (how != PackageInstaller.STATUS_SUCCESS && how != PackageInstaller.STATUS_FAILURE_ABORTED) failed()
            }
        }
        c.registerReceiver(answer, IntentFilter(name), Context.RECEIVER_NOT_EXPORTED)
        val back = PendingIntent.getBroadcast(c, 0, Intent(name).setPackage(c.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
        try { c.packageManager.packageInstaller.uninstall(pkg, back.intentSender) } catch (e: Exception) { c.unregisterReceiver(answer); failed() }
    }
}
