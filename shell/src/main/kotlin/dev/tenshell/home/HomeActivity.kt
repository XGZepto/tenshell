package dev.tenshell.home

import android.app.Activity
import android.app.WindowConfiguration
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.UserHandle
import android.view.KeyEvent
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import dev.tenshell.hub.Attaches
import dev.tenshell.hub.HubPage
import dev.tenshell.kit.Pages
import dev.tenshell.system.Lamp
import dev.tenshell.system.ShellService
import dev.tenshell.system.homeIntent
import dev.tenshell.ui.Look

class HomeActivity : Activity(), Attaches, dev.tenshell.people.Asks {
    private var spare = false
    private lateinit var home: HomeView
    private lateinit var pages: Pages
    private lateinit var card: dev.tenshell.kit.Dialog
    private lateinit var name: NameCard
    private lateinit var menu: dev.tenshell.kit.Menu
    private val apps by lazy { getSystemService(LauncherApps::class.java) }
    private val changes = object : LauncherApps.Callback() {
        override fun onPackageRemoved(name: String, user: UserHandle) = home.loadApps()
        override fun onPackageAdded(name: String, user: UserHandle) = home.loadApps()
        override fun onPackageChanged(name: String, user: UserHandle) = home.loadApps()
        override fun onPackagesAvailable(names: Array<String>, user: UserHandle, replacing: Boolean) = home.loadApps()
        override fun onPackagesUnavailable(names: Array<String>, user: UserHandle, replacing: Boolean) = home.loadApps()
    }

    // With home in front already Android says nothing of the End key but this, and only here without a reason.
    private val end = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (inFront && i.getStringExtra("reason") == null) home.goHome() } }

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        // SystemUI also starts home as its list of recent apps: there is one home, and this is not it.
        if (resources.configuration.windowConfiguration.activityType == WindowConfiguration.ACTIVITY_TYPE_RECENTS) {
            spare = true
            intent.getStringExtra("talk")?.let { startActivity(homeIntent(this).putExtra("talk", it)) }
            finish(); return
        }
        window.setDecorFitsSystemWindows(false)
        Look.load(this); Look.paper(this); dev.tenshell.mail.Post.start(this)
        val list = HubPage(this)
        pages = Pages(this, list, true); pages.out = { home.back() }
        home = HomeView(this); home.toHub = { at -> if (at) { pages.requestFocus(); pages.top.seen() } else { pages.hideKeys(); home.requestFocus() } }
        card = dev.tenshell.kit.Dialog(this); menu = dev.tenshell.kit.Menu(this, null); menu.closed = { home.requestFocus() }
        home.ask = { title, words, acts -> card.ask(title, words, *acts) }; name = NameCard(this); home.name = { title, yes, now, done -> name.ask(title, yes, now) { done(it); home.requestFocus() } }; home.menu = { menu.open(it, emptyList()) }
        setContentView(FrameLayout(this).apply { clipChildren = false; addView(pages); addView(list.shade); addView(home); addView(menu); addView(card); addView(name) })
        list.news = { home.invalidate(); Lamp.set(this, list.unread) }
        hub = list
        window.insetsController?.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
        apps.registerCallback(changes)
        registerReceiver(end, IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS), RECEIVER_EXPORTED)
        home.loadApps()
        view = home; home.requestFocus()
        // Started again after its process was gone, home is handed its old errand once more: only the new one counts, and that comes by itself.
        if (saved == null) intent.getStringExtra("talk")?.let { home.showHub(); list.talk(it, true) }
        // The first letter is not to wait for the engine that shows it.
        home.postDelayed({ android.os.Looper.myQueue().addIdleHandler { dev.tenshell.mail.LetterView.warm(this); false } }, 2500)
        // Without this Back would end home itself.
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY) { when { name.up -> name.finish(false); card.up -> { card.dismiss(); home.endEdit() }; menu.up -> menu.close(); home.atHub -> pages.back(); else -> home.back() } }
    }

    override fun onResume() { super.onResume(); if (spare) return; inFront = true; ShellService.bar?.invalidate(); home.loadFrames(); hub?.refresh(); pages.top.seen() }
    override fun onPause() { super.onPause(); if (spare) return; inFront = false; card.dismiss(); menu.close(); name.finish(true); name.finish(false); home.endEdit(); ShellService.bar?.invalidate() }
    override fun onDestroy() { super.onDestroy(); if (spare) return; unregisterReceiver(end); apps.unregisterCallback(changes); if (view === home) view = null }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); if (!spare) pages.restyle() }

    // The hang-up and home keys: to the first page of apps, or the Active Frames when some are open. An open message stays where it is.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // End behind the lock: Android makes it "home"; for the PIN page it is "leave".
        if (intent.hasCategory(Intent.CATEGORY_HOME) && !intent.hasExtra("talk") && getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) sendBroadcast(Intent(dev.tenshell.system.Keys.END).setPackage(packageName).addFlags(Intent.FLAG_RECEIVER_FOREGROUND))
        val talk = intent.getStringExtra("talk"); if (talk != null) { val there = inFront && home.atHub; if (!home.isLaidOut) home.showHub(); home.hubFrom(inFront); hub?.talk(talk, !there) } else if (inFront) home.goHome()
    }

    private val tap = dev.tenshell.kit.Tap()
    override fun dispatchKeyEvent(e: KeyEvent): Boolean = if (e.keyCode == KeyEvent.KEYCODE_MENU) tap.of(e) { super.dispatchKeyEvent(it) } else super.dispatchKeyEvent(e)

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean =
        when {
            name.up -> super.onKeyDown(code, e)
            card.up -> card.key(code, e) || super.onKeyDown(code, e)
            menu.up -> menu.key(code, e) || super.onKeyDown(code, e)
            home.atHub -> pages.key(code, e) || super.onKeyDown(code, e)
            code == KeyEvent.KEYCODE_MENU && home.editing -> home.key(code)
            code == KeyEvent.KEYCODE_MENU -> { if (e.repeatCount == 0) ShellService.sheet?.toggle(); true }
            else -> home.key(code, e.repeatCount > 0) || super.onKeyDown(code, e)
        }
    override fun onKeyUp(code: Int, e: KeyEvent) = home.keyUp(code) || !card.up && !menu.up && home.atHub && pages.key(code, e) || super.onKeyUp(code, e)

    override val seen get() = inFront && home.atHub
    private val asker = dev.tenshell.kit.Asker(this)
    override fun ask(i: Intent, got: (Intent) -> Unit) = asker.ask(i, got)
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { super.onActivityResult(code, result, data); asker.got(code, result, data) }

    companion object {
        var view: HomeView? = null
        var hub: HubPage? = null
        var inFront = false
    }
}
