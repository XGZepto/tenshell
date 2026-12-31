package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.ActionMode
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuInflater
import android.view.MotionEvent
import android.view.View
import com.android.internal.view.menu.MenuBuilder
import dev.tenshell.system.Swipe
import dev.tenshell.ui.Look

/** BlackBerry 10 selection toolbar with cut, copy, paste, select all and share. A name shows on press or focus. */
class EditBar(context: Context, private val pages: Pages) : View(context) {
    private var items = emptyList<Int>(); private var run: (Int) -> Unit = {}
    private val about = Rect()
    var up = false; private set
    /** The button the trackpad has focused. -1 while the arrow keys still move in the text. */
    var lit = -1; private set
    private var down = -1; private val dark = Glide { invalidate() }; private var darkOn = -1; private val tip = Glide { invalidate() }
    private val shown = Glide { invalidate() }
    private val card = Paint(Paint.ANTI_ALIAS_FLAG).apply { setShadowLayer(10f, 0f, 3f, 0x66000000) }
    private val fill = Paint(); private val name = Look.text(19f, Look.regular, Color.WHITE, Paint.Align.CENTER)

    /** [about]: the bounds of the selected text in the window. */
    fun open(items: List<Int>, about: Rect, lit: Int = -1, run: (Int) -> Unit) {
        val them = ORDER.filter { it in items }; if (them.isEmpty()) { close(); return }
        this.items = them; this.run = run; this.about.set(about); this.lit = lit.coerceAtMost(them.size - 1); down = -1
        if (!up) { up = true; shown.go(1f, 160f, ease = Swipe::outQuad) }; invalidate()
    }
    fun near(r: Rect) { about.set(r); invalidate() }
    fun close() { if (up) { up = false; lit = -1; down = -1; shown.go(0f, 160f, ease = Swipe::outQuad) } }

    private val wide get() = items.size * 81f - 1
    private val left get() = (about.exactCenterX() - wide / 2).coerceIn(7f, 720f - 7f - wide)
    /** Above the text if there is room, else below the handles, else over its middle. */
    private val top get() = if (about.top - GAP - CELL >= Page.BAR + 3) about.top - GAP - CELL else if (about.bottom + UNDER + CELL <= 720f - pages.top.lift - 3) about.bottom + UNDER else ((about.top.coerceAtLeast(40) + about.bottom.coerceAtMost(720)) / 2f - CELL / 2)

    override fun onDraw(c: Canvas) {
        val s = shown.at; if (s <= 0f || items.isEmpty()) return
        val x = left; val y = top + (1 - s) * 20f
        val layer = if (s < 1f) c.saveLayerAlpha(0f, 0f, 720f, 720f, (255 * s).toInt()) else c.save()
        card.color = 0xFFFAFAFA.toInt(); c.drawRoundRect(x, y, x + wide, y + CELL, 5f, 5f, card)
        for ((n, id) in items.withIndex()) {
            val at = x + n * 81f
            if (n > 0) { fill.color = 0xFFC8C8C8.toInt(); c.drawRect(at - 1, y, at, y + CELL, fill) }
            val on = n == lit; val pressed = if (n == down) 1f else if (n == darkOn) dark.at else 0f
            if (on) { fill.color = Look.FOCUS; c.drawRect(at, y, at + 80f, y + CELL, fill) }
            if (pressed > 0) { fill.color = Color.argb((255 * pressed).toInt(), 0, 0, 0); c.drawRect(at, y, at + 80f, y + CELL, fill) }
            Look.icon(c, ICONS.getValue(id), at + 40f, y + 40f, 48f, if (on || pressed > .5f) Color.WHITE else 0xFF404040.toInt())
        }
        val told = if (down >= 0) down else lit
        if (told >= 0 && told < items.size) {
            val words = NAMES.getValue(items[told]); val w = name.measureText(words) + 24f; val mid = (x + told * 81f + 40f).coerceIn(w / 2 + 4, 716f - w / 2); val a = if (down >= 0) tip.at else 1f
            val high = if (y - 47f > Page.BAR) y - 47f else y + CELL + 14f
            fill.color = Color.argb((0xE9 * a).toInt(), 0x3C, 0x3C, 0x3C); c.drawRect(mid - w / 2, high, mid + w / 2, high + 33f, fill); name.alpha = (255 * a).toInt(); c.drawText(words, mid, high + 23f, name)
        }
        c.restoreToCount(layer)
    }

    private fun at(e: MotionEvent) = if (e.y < top || e.y > top + CELL || e.x < left || e.x >= left + wide) -1 else ((e.x - left) / 81f).toInt().coerceAtMost(items.size - 1)
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!up) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { val n = at(e); if (n < 0) return false; down = n; tip.set(0f); tip.go(1f, 120f) }
            MotionEvent.ACTION_MOVE -> if (at(e) != down) down = -1
            MotionEvent.ACTION_UP -> { val n = down; down = -1; if (n >= 0) { darkOn = n; dark.set(1f); dark.go(0f, 200f, ease = Glide::straight); go(n) } }
            MotionEvent.ACTION_CANCEL -> down = -1
        }
        invalidate(); return true
    }
    private fun go(n: Int) { val id = items.getOrNull(n) ?: return; run(id) }

    /** A trackpad click moves focus into the toolbar. */
    fun enter() { if (up && lit < 0) { lit = 0; invalidate() } }
    fun key(code: Int, e: KeyEvent): Boolean {
        if (!up || lit < 0) return false
        if (e.action == KeyEvent.ACTION_DOWN) when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> lit = (lit - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> lit = (lit + 1).coerceAtMost(items.size - 1)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) go(lit)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> lit = -1
            else -> { close(); return false }
        }
        invalidate(); return true
    }

    /** Android's text selection mode, with this toolbar in place of Android's. */
    inner class Mode(private val from: View, private val back: ActionMode.Callback) : ActionMode() {
        private val menu = MenuBuilder(context); private val place = Rect(); private val at = IntArray(2); private var over = false
        private val again = Runnable { if (!over) show() }
        fun begin(): Mode? { type = TYPE_FLOATING; if (!back.onCreateActionMode(this, menu)) return null; mode?.finish(); mode = this; invalidate(); return this }
        private fun show() {
            measure(); open((0 until menu.size()).map { menu.getItem(it) }.filter { it.isVisible && it.isEnabled }.map { it.itemId }, place) { id ->
                val f = from as? Field
                if (id == android.R.id.copy && f != null) f.copied { f.onTextContextMenuItem(id) } else menu.findItem(id)?.let { back.onActionItemClicked(this, it) }
            }
        }
        private fun measure() {
            if (back is Callback2) back.onGetContentRect(this, from, place) else place.set(0, 0, from.width, from.height)
            from.getLocationInWindow(at); place.offset(at[0], at[1]); place.top = place.top.coerceAtLeast(at[1]); place.bottom = place.bottom.coerceAtMost(at[1] + from.height)
        }
        override fun invalidate() { back.onPrepareActionMode(this, menu); if (!over) show() }
        override fun invalidateContentRect() { measure(); if (up) near(place) }
        override fun hide(ms: Long) { removeCallbacks(again); if (ms <= 0) { again.run(); return }; close(); if (ms < 100000) postDelayed(again, ms) }
        override fun finish() { if (over) return; over = true; removeCallbacks(again); if (mode === this) mode = null; close(); back.onDestroyActionMode(this) }
        override fun getMenu(): Menu = menu
        override fun getMenuInflater() = MenuInflater(context)
        override fun setTitle(t: CharSequence?) {}
        override fun setTitle(t: Int) {}
        override fun setSubtitle(t: CharSequence?) {}
        override fun setSubtitle(t: Int) {}
        override fun setCustomView(v: View?) {}
        override fun getTitle(): CharSequence = ""
        override fun getSubtitle(): CharSequence = ""
        override fun getCustomView(): View? = null
    }
    var mode: Mode? = null; private set

    private companion object {
        const val CELL = 80f; const val GAP = 14f; const val UNDER = 57f
        val ORDER = listOf(android.R.id.cut, android.R.id.copy, android.R.id.paste, android.R.id.startSelectingText, android.R.id.selectAll, android.R.id.shareText)
        val ICONS = mapOf(android.R.id.cut to "scissors", android.R.id.copy to "copy", android.R.id.paste to "clipboard-text", android.R.id.startSelectingText to "textbox", android.R.id.selectAll to "selection-all", android.R.id.shareText to "share-network")
        val NAMES = mapOf(android.R.id.cut to "Cut", android.R.id.copy to "Copy", android.R.id.paste to "Paste", android.R.id.startSelectingText to "Select", android.R.id.selectAll to "Select All", android.R.id.shareText to "Share")
    }
}
