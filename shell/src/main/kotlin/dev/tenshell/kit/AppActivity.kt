package dev.tenshell.kit

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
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
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { pages.back() }
        ink(); if (saved == null) asked(intent)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); intent = i; asked(i) }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); pages.restyle(); ink() }
    private fun ink() = window.insetsController?.setSystemBarsAppearance(if (Look.colors(this).surface == -1) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS else 0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)

    override fun onKeyDown(code: Int, e: KeyEvent) = pages.key(code, e) || super.onKeyDown(code, e)
    override fun onKeyUp(code: Int, e: KeyEvent) = pages.key(code, e) || super.onKeyUp(code, e)

    private var front = false
    override val seen get() = front
    override fun onResume() { super.onResume(); front = true; pages.top.seen() }
    override fun onPause() { super.onPause(); front = false }

    private val picker = Picker(this)
    override fun pick(got: (Uri) -> Unit) = picker.pick(got)
    override fun onActivityResult(code: Int, result: Int, data: Intent?) { super.onActivityResult(code, result, data); picker.got(code, data); if (code == ASK) { if (result == RESULT_OK && data != null) wait?.invoke(data); wait = null } }
    private var wait: ((Intent) -> Unit)? = null
    override fun ask(i: Intent, got: (Intent) -> Unit) { wait = got; try { startActivityForResult(i, ASK) } catch (e: Exception) { wait = null } }
    private companion object { const val ASK = 42 }
}

/** Android's own chooser of pictures. */
class Picker(private val a: Activity) {
    private var wait: ((Uri) -> Unit)? = null
    fun pick(got: (Uri) -> Unit) { wait = got; a.startActivityForResult(Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"), PICK) }
    fun got(code: Int, data: Intent?) { if (code == PICK) { data?.data?.let { wait?.invoke(it) }; wait = null } }
    private companion object { const val PICK = 41 }
}
