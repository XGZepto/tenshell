package dev.tenshell.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import dev.tenshell.ui.Look

/** One page of ours, on the Classic's 720 by 720 with the status bar's 40 at its top. */
abstract class Page(context: Context) : FrameLayout(context) {
    lateinit var pages: Pages
    var colors = Look.colors(context); private set
    protected val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    /** How far the word bar pushes the foot up. */
    var lift = 0; private set
    /** The page this one is a tab of. */
    var host: Page? = null
    val onTop get() = isAttachedToWindow && isShown && pages.top === (host ?: this)
    val foot = Foot(context)
    /** The bar one sees at the foot. */
    open val bottom get() = foot

    init { setWillNotDraw(false); clipChildren = false; defaultFocusHighlightEnabled = false; addView(foot, LayoutParams(W.toInt(), Foot.TALL).apply { topMargin = (H - Foot.TALL).toInt() }) }

    /** In front, for the first time or again. */
    open fun came() {}
    open fun left() {}
    /** The page over it wants this gone from its list. */
    open fun erase(key: String) {}
    /** Looked at again: home or another app was over it. */
    open fun seen() {}
    /** Leaves something of its own; false when there is nothing and the page itself goes. */
    open fun back() = false
    open fun key(code: Int, e: KeyEvent) = false
    open fun keyUp(code: Int, e: KeyEvent) = false
    /** The menu under the three dots. */
    open fun acts(): List<Act> = emptyList()
    /** The menu of what the trackpad stands on, behind MORE. */
    open fun litActs(): Held? = null
    /** Whether a drag to the right from here may take the page back. */
    open fun lets(x: Float, y: Float) = true
    open fun restyle() { colors = Look.colors(context); invalidate(); foot.invalidate() }

    open fun lift(px: Int) { if (lift != px) { lift = px; foot.translationY = -px.toFloat(); requestLayout(); invalidate() } }

    fun put(v: View, x: Int, y: Int, w: Int, h: Int) = addView(v, indexOfChild(foot), LayoutParams(w, h).apply { leftMargin = x; topMargin = y })

    /** BB10's title bar: 76 px and the accent's 4. */
    protected fun title(c: Canvas, name: String) {
        head(c)
        c.drawText(name, 18f, 94f, big.apply { color = colors.text; typeface = Look.semibold; textAlign = Paint.Align.LEFT })
    }
    protected fun head(c: Canvas, foot: Float = TOP) {
        fill.color = colors.chrome; c.drawRect(0f, 0f, W, foot - 4f, fill)
        fill.color = Look.ACCENT; c.drawRect(0f, foot - 4f, W, foot, fill)
    }
    protected val big = Look.text(38f, Look.semibold, 0)

    companion object { const val W = 720f; const val H = 720f; const val BAR = 40f; const val TOP = 120f; const val FOOT = 624f }
}
