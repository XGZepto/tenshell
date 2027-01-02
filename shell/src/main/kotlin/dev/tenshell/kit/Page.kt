package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import dev.tenshell.ui.Look

/** A page on the Classic's 720 by 720 screen, with a 40 px status bar at the top. */
abstract class Page(context: Context) : FrameLayout(context) {
    lateinit var pages: Pages
    var colors = Look.colors(context); protected set
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    /** How far the keyboard pushes the bottom bar up. */
    var lift = 0; private set
    /** The tabbed page that contains this page. */
    var host: Page? = null
    val onTop get() = isAttachedToWindow && isShown && pages.top === (host ?: this)
    val foot = Foot(context)
    /** The visible bottom bar. */
    open val bottom get() = foot

    init { setWillNotDraw(false); clipChildren = false; defaultFocusHighlightEnabled = false; addView(foot, LayoutParams(W.toInt(), Foot.TALL).apply { topMargin = (H - Foot.TALL).toInt() }) }

    /** Called when the page comes to the front. */
    open fun came() {}
    open fun left() {}
    /** Removes the item with [key], at the request of the page above. */
    open fun erase(key: String) {}
    /** Called when the app returns to the screen. */
    open fun seen() {}
    /** Closes something open on the page. Return false to close the page itself. */
    open fun back() = false
    open fun key(code: Int, e: KeyEvent) = false
    open fun keyUp(code: Int, e: KeyEvent) = false
    /** Actions in the three dot menu. */
    open fun acts(): List<Act> = emptyList()
    /** The focused item's menu, opened with MORE. */
    open fun litActs(): Held? = null
    /** The menu for several selected items, or null when nothing is being selected. */
    open fun chosen(): Held? = null
    /** Whether a right swipe starting here may go back. */
    open fun lets(x: Float, y: Float) = true
    open fun restyle() { colors = Look.colors(context); invalidate(); foot.invalidate() }

    open fun lift(px: Int) { if (lift != px) { lift = px; foot.translationY = -px.toFloat(); requestLayout(); invalidate() } }

    fun put(v: View, x: Int, y: Int, w: Int, h: Int) = addView(v, indexOfChild(foot), LayoutParams(w, h).apply { leftMargin = x; topMargin = y })

    /** BlackBerry 10 title bar, 76 px plus a 4 px accent line. */
    protected fun title(c: Canvas, name: String) {
        head(c)
        c.drawText(name, 18f, 94f, big.apply { color = colors.text; typeface = Look.semibold; textAlign = Paint.Align.LEFT })
    }
    protected fun head(c: Canvas, foot: Float = TOP) {
        fill.color = colors.chrome; c.drawRect(0f, 0f, W, foot - 4f, fill)
        Look.line(c, foot - 4f, foot, W)
    }
    protected val big = Look.text(37.5f, Look.semibold, 0)

    companion object { const val W = 720f; const val H = 720f; const val BAR = 40f; const val TOP = 120f; const val FOOT = 624f }
}
