package dev.tenshell.clock

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SoundEffectConstants
import dev.tenshell.kit.Act
import dev.tenshell.kit.Entry
import dev.tenshell.kit.Foot
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row

/** One of the four tabs of the clock: what is above the rows, the rows and the bar. */
abstract class Face(val page: ClockPage, val name: String, val icon: String) {
    val context: Context get() = page.context
    abstract val top: Float
    open fun rows(): List<Row> = emptyList()
    abstract fun draw(c: Canvas)
    /** Drawn over the rows. */
    open fun over(c: Canvas) {}
    abstract fun foot(f: Foot)
    open fun acts(): List<Act> = emptyList()
    /** Takes a finger at (x, y), for example on a dial. */
    open fun grab(x: Float, y: Float) = false
    open fun drag(x: Float, y: Float) {}
    open fun let(kept: Boolean) {}
    open fun letter(code: Int) = false
    /** ms until it has to be drawn again. */
    open fun wait(): Long = 1000 - System.currentTimeMillis() % 1000
}

/** The clock: Alarm Clock, World Clock, Stopwatch and Timer, chosen in the side panel. */
class ClockPage(context: Context) : ListPage(context) {
    private val kept = Clock.kept(context)
    private val faces = listOf(AlarmFace(this), WorldFace(this), WatchFace(this), TimerFace(this))
    private var tab = kept.getInt("tab", 0).coerceIn(0, 3)
    private val face get() = faces[tab]
    override val name get() = face.name
    override val top get() = face.top
    override val searches get() = false
    override val empty = ""
    override val entry get() = face.name
    override fun entries() = faces.mapIndexed { n, f -> Entry(f.name, f.icon, f.name) { look(n) } }
    private val heard = { load() }

    init { load() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Clock.hear(heard); load() }
    override fun onDetachedFromWindow() { Clock.unhear(heard); super.onDetachedFromWindow() }
    override fun came() = load()
    override fun seen() = load()

    fun look(n: Int) { if (n != tab) { selectNone(); tab = n; kept.edit().putInt("tab", n).apply(); scroll.to(0f); foot.light(-1) }; load() }
    fun load() {
        show(face.rows())
        foot.set { start = Foot.Start.PANEL; onStart = { slide(if (panelOut) 0f else OPEN) }; left = null; main = null; right = null; middle = null; face.foot(this); dots = face.acts().isNotEmpty(); onDots = { pages.menu() } }
        foot.invalidate()
    }
    override fun acts() = face.acts()
    override fun picked(keys: Set<String>) = (face as? WorldFace)?.picked(keys).orEmpty()
    fun click() = playSoundEffect(SoundEffectConstants.CLICK)

    private val again = Runnable { invalidate() }
    override fun ground(c: Canvas) {
        fill.color = Color.BLACK; c.drawRect(0f, 0f, W, H, fill); face.draw(c)
        removeCallbacks(again); if (isShown) postDelayed(again, face.wait())
    }
    override fun bar(c: Canvas) {}
    override fun over(c: Canvas) = face.over(c)

    private var holds = false
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.rawX; val y = e.rawY
        if (e.actionMasked == MotionEvent.ACTION_DOWN) holds = panel.at == 0f && y < FOOT && face.grab(x, y)
        if (!holds) return super.onTouchEvent(e)
        when (e.actionMasked) { MotionEvent.ACTION_MOVE -> face.drag(x, y); MotionEvent.ACTION_UP -> { holds = false; face.let(true) }; MotionEvent.ACTION_CANCEL -> { holds = false; face.let(false) } }
        invalidate(); return true
    }
    override fun lets(x: Float, y: Float) = y < BAR || tab == 1 || tab == 2
    override fun letter(code: Int, e: KeyEvent) = face.letter(code) || super.letter(code, e)
}
