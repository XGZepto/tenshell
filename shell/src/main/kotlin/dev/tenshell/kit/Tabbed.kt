package dev.tenshell.kit

import android.content.Context
import android.view.KeyEvent

/** An app with tabs along its foot: a page for each, one shown at a time, the others as they were left. */
open class Tabbed(context: Context, protected val panes: List<Page>, private var tabs: List<Tab>) : Page(context) {
    var open = 0; private set
    val pane get() = panes[open]
    override val bottom get() = pane.foot

    init {
        foot.visibility = GONE
        for (p in panes) { p.host = this; addView(p); p.visibility = INVISIBLE; p.foot.onTab = ::turn }
        panes[0].visibility = VISIBLE; mark()
    }
    override fun onAttachedToWindow() { panes.forEach { it.pages = pages }; super.onAttachedToWindow() }

    private fun mark() = panes.forEach { it.foot.set { tabs = this@Tabbed.tabs; open = this@Tabbed.open } }
    fun fresh(n: Int, count: Int) { if (tabs[n].fresh == count) return; tabs = tabs.mapIndexed { i, t -> if (i == n) Tab(t.name, t.icon, count) else t }; mark() }

    fun turn(n: Int) {
        if (n == open) { pane.foot.light(-1); again(); return }
        val old = pane; val lit = old.foot.lit >= 0
        old.left(); old.foot.light(-1); old.visibility = INVISIBLE; open = n; mark()
        pane.visibility = VISIBLE; pages.requestFocus(); pages.hideKeys(); pane.came(); turned()
        // One who came by trackpad goes on from the tab.
        if (lit) { pane.foot.enter(); (pane as? ListPage)?.toTabs() }
    }
    protected open fun turned() {}
    /** The open tab pressed once more. */
    protected open fun again() {}

    override fun came() = pane.came()
    override fun left() = pane.left()
    override fun seen() = pane.seen()
    override fun back() = pane.back()
    override fun key(code: Int, e: KeyEvent) = pane.key(code, e)
    override fun keyUp(code: Int, e: KeyEvent) = pane.keyUp(code, e)
    override fun acts() = pane.acts()
    override fun litActs() = pane.litActs()
    override fun erase(key: String) = pane.erase(key)
    override fun lets(x: Float, y: Float) = pane.lets(x, y)
    override fun lift(px: Int) { super.lift(px); panes.forEach { it.lift(px) } }
    override fun restyle() { super.restyle(); panes.forEach { it.restyle() } }
}
