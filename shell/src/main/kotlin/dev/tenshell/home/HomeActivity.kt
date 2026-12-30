package dev.tenshell.home

import android.app.Activity
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.UserHandle
import android.view.KeyEvent
import android.view.WindowInsets
import android.view.WindowInsetsController

class HomeActivity : Activity() {
    private lateinit var home: HomeView
    private val apps by lazy { getSystemService(LauncherApps::class.java) }
    private val changes = object : LauncherApps.Callback() {
        override fun onPackageRemoved(name: String, user: UserHandle) = home.loadApps()
        override fun onPackageAdded(name: String, user: UserHandle) = home.loadApps()
        override fun onPackageChanged(name: String, user: UserHandle) = home.loadApps()
        override fun onPackagesAvailable(names: Array<String>, user: UserHandle, replacing: Boolean) = home.loadApps()
        override fun onPackagesUnavailable(names: Array<String>, user: UserHandle, replacing: Boolean) = home.loadApps()
    }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.setDecorFitsSystemWindows(false)
        home = HomeView(this)
        setContentView(home)
        window.insetsController?.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        apps.registerCallback(changes)
        home.loadApps()
        view = home
    }

    override fun onResume() { super.onResume(); inFront = true; home.loadFrames() }
    override fun onPause() { super.onPause(); inFront = false }
    override fun onDestroy() { super.onDestroy(); apps.unregisterCallback(changes); if (view === home) view = null }

    // The hang-up and home keys: to the first page of apps, or the Active Frames when some are open.
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); if (inFront) home.goHome() }

    @Deprecated("") override fun onBackPressed() = home.back()

    companion object {
        var view: HomeView? = null
        var inFront = false
    }
}
