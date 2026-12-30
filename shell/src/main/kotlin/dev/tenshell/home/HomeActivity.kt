package dev.tenshell.home

import android.app.Activity
import android.app.StatusBarManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.UserHandle
import android.view.KeyEvent
import android.view.WindowInsetsController
import android.widget.FrameLayout
import dev.tenshell.hub.HubView
import dev.tenshell.ui.Look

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
        Look.load(this)
        val under = HubView(this)
        home = HomeView(this)
        setContentView(FrameLayout(this).apply { clipChildren = false; addView(under); addView(home) })
        under.news = { home.invalidate() }
        hub = under
        window.insetsController?.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        apps.registerCallback(changes)
        home.loadApps()
        view = home
    }

    override fun onResume() { super.onResume(); inFront = true; home.loadFrames(); hub?.refresh() }
    override fun onPause() { super.onPause(); inFront = false }
    override fun onDestroy() { super.onDestroy(); apps.unregisterCallback(changes); if (view === home) view = null }

    // The hang-up and home keys: to the first page of apps, or the Active Frames when some are open.
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); if (inFront) home.goHome() }

    @Deprecated("") override fun onBackPressed() { if (!home.atHub || hub?.back() != true) home.back() }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean =
        when {
            code == KeyEvent.KEYCODE_MENU -> { if (e.repeatCount == 0) quickSettings(); true }
            home.atHub -> hub?.key(code, e) == true || super.onKeyDown(code, e)
            else -> home.key(code) || super.onKeyDown(code, e)
        }

    private fun quickSettings() = getSystemService(StatusBarManager::class.java).expandSettingsPanel()

    companion object {
        var view: HomeView? = null
        var hub: HubView? = null
        var inFront = false
    }
}
