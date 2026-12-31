package dev.tenshell.kit

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowInsetsController
import android.window.OnBackInvokedDispatcher
import dev.tenshell.hub.Attaches
import dev.tenshell.people.Asks
import dev.tenshell.ui.Look

/** One of our own apps: a stack of pages. */
abstract class AppActivity : Activity(), Attaches, Asks {
    protected lateinit var pages: Pages
    abstract fun first(): Page
    /** Asked for something in particular. */
    open fun asked(i: Intent) {}

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        window.setDecorFitsSystemWindows(false); Look.load(this)
        pages = Pages(this, first(), false); pages.out = { moveTaskToBack(true) }
        setContentView(pages); pages.requestFocus(); pages.first.came()
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY) { pages.back() }
        ink(); if (saved == null) asked(intent)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); intent = i; asked(i) }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); pages.restyle(); ink() }
    private fun ink() = window.insetsController?.setSystemBarsAppearance(if (Look.colors(this).bright) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)

    private val tap = Tap()
    override fun dispatchKeyEvent(e: KeyEvent): Boolean = if (e.keyCode == KeyEvent.KEYCODE_MENU) tap.of(e) { super.dispatchKeyEvent(it) } else super.dispatchKeyEvent(e)
    override fun onKeyDown(code: Int, e: KeyEvent) = pages.key(code, e) || super.onKeyDown(code, e)
    override fun onKeyUp(code: Int, e: KeyEvent) = pages.key(code, e) || super.onKeyUp(code, e)

    private var front = false
    override val seen get() = front
    override fun onResume() { super.onResume(); front = true; pages.top.seen() }
    override fun onPause() { super.onPause(); front = false }

    private val asker = Asker(this)
    override fun ask(i: Intent, got: (Intent) -> Unit) = asker.ask(i, got)
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { super.onActivityResult(code, result, data); asker.got(code, result, data) }
}

/** Something another app gives back. */
class Asker(private val a: Activity) {
    private var wait: ((Intent) -> Unit)? = null
    fun ask(i: Intent, got: (Intent) -> Unit) { wait = got; try { a.startActivityForResult(i, ASK) } catch (e: Exception) { wait = null } }
    fun got(code: Int, result: Int, data: Intent?) { if (code != ASK) return; val w = wait; wait = null; if (result == Activity.RESULT_OK) w?.invoke(data ?: Intent()) }
    private companion object { const val ASK = 42 }
}
