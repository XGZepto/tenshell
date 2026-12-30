package dev.tenshell.system

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.view.KeyEvent
import android.view.MotionEvent
import dev.tenshell.kit.Act
import dev.tenshell.kit.AppActivity
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Glide
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Page
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.ui.Look
import kotlin.math.abs
import kotlin.math.roundToInt

/** From Android's Settings or the held Settings switch. */
class TilesActivity : AppActivity() { override fun first(): Page = TilesPage(this).also { it.done = ::finish } }

/** Which switches stand in Quick Settings, and in what order. */
class TilesPage(context: Context) : ListPage(context) {
    override val name = "Quick Settings"
    var done: () -> Unit = {}
    private var ids = Tiles.list(context).map { it.id }
    private var arranging = false
    /** The row in hand, where its top is from its own place, and those that make room for it. */
    private var hand: String? = null
    private var offset = 0f
    private var from = 0f; private var y1 = 0f; private var slid0 = 0f
    private val aside = HashMap<String, Glide>()
    private var fresh: String? = null; private val rise = Glide(1f) { invalidate() }
    private val step = (88f * Type.k).roundToInt()

    init { bar(); list() }

    private fun bar() = foot.set {
        start = Foot.Start.BACK; onStart = { pages.back() }
        pair = listOf(Act("Restore Defaults", "restore", on = !arranging) { Tiles.restore(context); ids = Tiles.list(context).map { it.id }; list() },
            if (arranging) Act("Save", "save") { Tiles.arrange(context, ids); arrange(false) } else Act("Rearrange", "rearrange") { arrange(true) })
    }
    private fun arrange(on: Boolean) { arranging = on; hand = null; aside.clear(); fresh = null; if (!on) ids = Tiles.list(context).map { it.id }; bar(); list() }
    private fun list() = show(ids.map { id -> Switch(Tiles.all.first { it.id == id }) })

    override fun back(): Boolean { if (hand != null) { drop(); return true }; if (arranging) { arrange(false); return true }; done(); return true }

    private inner class Switch(val of: Tiles.Kind) : Row(of.id, step.toFloat()) {
        override val name get() = of.name
        override fun open() { if (arranging) { if (hand == null) { hand = key; offset = 0f; invalidate() } else drop() } else { Tiles.show(context, key, !Tiles.shown(context, key)); invalidate() } }
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            if (key == hand) return
            face(c, y, lit, if (key == fresh) rise.at else 1f)
        }
        fun face(c: Canvas, y: Float, lit: Boolean, a: Float) {
            val yes = Tiles.shown(context, key); val mid = y + tall / 2 - 1f
            Look.tile(c, of.icon, 44f, mid, Look.fade(if (lit) Color.WHITE else if (yes) Look.ACCENT else if (colors.bright) 0xFF323232.toInt() else Color.WHITE, a))
            Type.name.typeface = Look.regular; Type.name.color = Look.fade(if (lit) Color.WHITE else colors.text, a)
            c.drawText(of.name, 97f, y + tall / 2 + 11f * Type.k, Type.name)
            if (arranging) { paint.color = Look.fade(if (lit) Color.WHITE else colors.second, a * .6f); for (i in -1..1) c.drawRect(660f, mid + i * 8f - 1f, 694f, mid + i * 8f + 1f, paint) }
            else {
                paint.shader = null; paint.color = Look.fade(if (yes) Look.ACCENT else if (colors.bright) 0xFFDCDCDC.toInt() else 0xFF3C3C3C.toInt(), a)
                if (yes) { paint.shader = LinearGradient(0f, mid - 20f, 0f, mid + 20f, 0xFF0092CC.toInt(), 0xFF087099.toInt(), Shader.TileMode.CLAMP) }
                c.drawRoundRect(664f, mid - 20f, 704f, mid + 20f, 5f, 5f, paint); paint.shader = null
                if (yes) Look.icon(c, "check-bold", 684f, mid, 36f, Color.WHITE)
            }
        }
    }

    override fun shift(key: String) = aside[key]?.at ?: 0f

    /** The row in hand lies over the rest. */
    override fun over(c: Canvas) {
        val k = hand ?: return; val r = rows.firstOrNull { it.key == k } as? Switch ?: return
        c.save(); c.clipRect(0f, top, W, foots)
        val y = place(k) + offset; val lit = at == On.LIST
        paint.color = if (lit) Look.FOCUS else colors.surface; c.drawRect(0f, y, W, y + r.tall, paint)
        paint.color = colors.bandRule; c.drawRect(0f, y + r.tall - 2f, W, y + r.tall, paint)
        r.face(c, y, lit, 1f)
        c.restore()
        if (dragging1) creep()
    }
    private fun place(k: String) = top + ids.indexOf(k) * step - scroll.at

    // ---- by the finger, from the three lines

    private var dragging1 = false
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val y = e.rawY
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (hand != null) drop()
                val r = if (arranging && e.rawX > 630f) rowAt(e.rawX, y) else null
                if (r != null) { light(null); scroll.grab(); hand = r.key; dragging1 = true; from = y; y1 = y; slid0 = place(r.key); offset = 0f; invalidate(); return true }
            }
            MotionEvent.ACTION_MOVE -> if (dragging1) { y1 = y; follow(); return true }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging1) { drop(); return true }
        }
        return super.onTouchEvent(e)
    }
    private fun follow() {
        val k = hand ?: return
        val want = (slid0 + y1 - from).coerceIn(top - step / 2f, foots - step / 2f)
        while (true) { val d = want - place(k); if (abs(d) <= step / 2f || !swap(k, if (d > 0) 1 else -1)) break }
        offset = want - place(k); invalidate()
    }
    /** At the list's ends it goes on under the held row. */
    private fun creep() {
        val by = if (y1 < top + step / 2) -6f else if (y1 > foots - step / 2) 6f else return
        val to = (scroll.at + by).coerceIn(0f, scroll.end); if (to == scroll.at) return
        scroll.to(to); follow(); postInvalidateOnAnimation()
    }
    private fun swap(k: String, by: Int): Boolean {
        val n = ids.indexOf(k); val o = ids.getOrNull(n + by) ?: return false
        ids = ids.toMutableList().also { it[n] = o; it[n + by] = k }
        val g = aside.getOrPut(o) { Glide { invalidate() } }; g.set(g.at + by * step); g.go(0f, 200f)
        list(); return true
    }
    private fun drop() { fresh = hand; hand = null; dragging1 = false; offset = 0f; if (at != On.LIST) { rise.set(0f); rise.go(1f, 250f, ease = Glide::straight) } else rise.set(1f); invalidate() }

    // ---- by the trackpad: a click takes it, up and down move it, a click puts it down

    override fun key(code: Int, e: KeyEvent): Boolean {
        val k = hand
        if (k != null && !dragging1) when (code) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { swap(k, if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1); light(k); return true }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return true
        }
        return super.key(code, e)
    }
}
