package dev.tenshell.mail

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.Choreographer
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.widget.FrameLayout
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Field
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Page
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import kotlin.math.abs
import kotlin.math.max

/** A folder, or what holds some. [on]: the one that is open. */
class Node(val key: String, val icon: String, val name: String, val kids: List<Node> = emptyList(), val on: Boolean = false, val fresh: Int = 0, val go: (() -> Unit)?)

/** BB10's folders: a field to find one, and the tree of them. What is typed shows only those that match. */
class Tree(context: Context, private val out: () -> Unit) : FrameLayout(context) {
    var nodes = listOf<Node>(); private set
    private val open = HashSet<String>(); private var known = false
    private var flat = listOf<Pair<Node, Int>>()
    val field: Field = Field(context, "Find a Folder", 32f) { lay() }.apply { maxLines = 1; isSingleLine = true; enter = { flat.firstOrNull { it.first.go != null }?.first?.go?.invoke(); true }; way = { c -> if (c == KeyEvent.KEYCODE_DPAD_DOWN) step(1) else if (c == KeyEvent.KEYCODE_DPAD_UP) out(); true } }
    private var colors = Look.colors(context)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG); private val scroll = Scroll()
    var lit = -1; private set
    private var onDisc = false
    val inside get() = lit >= 0
    /** Down from the last of them. */
    var end: () -> Unit = {}
    fun leave() { lit = -1; invalidate() }

    init { setWillNotDraw(false); defaultFocusHighlightEnabled = false; addView(field, LayoutParams(674, 56).apply { leftMargin = 31; topMargin = 8 }) }
    fun restyle() { colors = Look.colors(context); field.restyle(); invalidate() }
    fun show(l: List<Node>) {
        nodes = l
        if (!known && l.isNotEmpty()) { known = true; fun way(n: Node): Boolean { val under = n.kids.any(::way); if (under) open += n.key; return n.on || under }; l.forEach(::way); if (l.size == 1) open += l[0].key }
        lay()
    }
    private fun lay() {
        val q = field.text.toString().trim(); val was = flat.getOrNull(lit)?.first?.key
        val out = ArrayList<Pair<Node, Int>>()
        fun walk(l: List<Node>, d: Int) { for (n in l) if (q.isEmpty()) { out += n to d; if (n.key in open) walk(n.kids, d + 1) } else { if (n.name.contains(q, true)) out += n to 0; walk(n.kids, 0) } }
        walk(nodes, 0); flat = out; if (lit >= 0) lit = out.indexOfFirst { it.first.key == was }.coerceAtLeast(0).coerceAtMost(out.size - 1); size(); invalidate()
    }
    private fun size() { scroll.end = max(0f, flat.size * ROW - (height - HEAD)); if (scroll.at > scroll.end) scroll.to(scroll.end) }
    override fun onSizeChanged(w: Int, h: Int, a: Int, b: Int) { super.onSizeChanged(w, h, a, b); size() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val bright = colors.bright
        fill.color = colors.surface; c.drawRect(0f, 0f, w, height.toFloat(), fill)
        if (scroll.step(Choreographer.getInstance().frameTimeNanos)) postInvalidateOnAnimation()
        c.save(); c.clipRect(0f, HEAD, w, height.toFloat())
        for ((i, e) in flat.withIndex()) {
            val (n, d) = e; val y = HEAD + i * ROW - scroll.at; if (y > height || y + ROW < HEAD) continue
            val on = i == lit && !onDisc; val x = 16f * d
            fill.color = if (on) Look.FOCUS else if (d > 0) (if (bright) 0xFFFCFCFC.toInt() else 0xFF0A0A0A.toInt()) else colors.surface; c.drawRect(0f, y, w, y + ROW - 2f, fill)
            if (i == pressed && (SystemClock.uptimeMillis() - pressedAt >= 100 || run { postInvalidateDelayed(100); false })) { fill.color = if (bright) 0x1A000000 else 0x26FFFFFF; c.drawRect(if (disc) 0f else 0f, y, if (disc) 88f + x else w, y + ROW - 2f, fill) }
            fill.color = colors.rule; c.drawRect(0f, y + ROW - 2f, w, y + ROW, fill)
            val my = y + 43f; val ink = if (on) Color.WHITE else colors.text
            if (n.kids.isNotEmpty()) {
                fill.color = if (i == lit && onDisc) Look.FOCUS else if (bright) 0xFFE6E6E6.toInt() else 0xFF323232.toInt(); c.drawCircle(44f + x, my + 1f, 17f, fill)
                fill.color = if (i == lit && onDisc) Color.WHITE else colors.text; c.drawRect(33f + x, my - .5f, 55f + x, my + 2.5f, fill); if (n.key !in open) c.drawRect(42.5f + x, my - 10f, 45.5f + x, my + 12f, fill)
            }
            Look.icon(c, n.icon, 128f + x, my, 56f, if (on) Color.WHITE else Look.ACCENT)
            name.color = Look.fade(ink, if (n.go == null) .5f else 1f); val s = Look.short(n.name, name, (if (n.fresh > 0) 600f else 640f) - 168f - x); c.drawText(s, 0, s.length, 168.5f + x, y + 57f, name)
            if (n.on) Look.icon(c, "check-bold", 684f, my, 32f, ink) else if (n.fresh > 0) { count.color = if (on) Color.WHITE else colors.second; c.drawText("${n.fresh}", 700f, y + 54f, count) }
        }
        c.restore()
        fill.color = colors.surface; c.drawRect(0f, 0f, w, HEAD, fill)
        fill.color = if (bright) 0xFFF4F4F4.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(16f, 8f, 704f, 64f, fill); fill.color = colors.rule; c.drawRect(0f, HEAD - 2f, w, HEAD, fill)
    }

    private fun toggle(n: Node) { if (!open.remove(n.key)) open += n.key; lay() }
    private val speed = VelocityTracker.obtain(); private var y0 = 0f; private var x0 = 0f; private var last = 0f; private var drags = false; private var pressed = -1; private var pressedAt = 0L; private var disc = false
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear(); speed.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent.requestDisallowInterceptTouchEvent(true); x0 = e.x; y0 = e.y; last = e.y; drags = scroll.moving; scroll.grab(); lit = -1
                pressed = if (drags || e.y < HEAD) -1 else ((e.y - HEAD + scroll.at) / ROW).toInt().takeIf { it in flat.indices } ?: -1; pressedAt = SystemClock.uptimeMillis()
                disc = flat.getOrNull(pressed)?.let { it.first.kids.isNotEmpty() && e.x < 88f + 16f * it.second } == true
            }
            MotionEvent.ACTION_MOVE -> { if (!drags && abs(e.y - y0) > 12) { drags = true; pressed = -1; last = e.y }; if (drags) { scroll.drag(e.y - last); last = e.y } else if (abs(e.x - x0) > 24) pressed = -1 }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { val n = flat.getOrNull(pressed)?.first; pressed = -1; if (drags) { speed.computeCurrentVelocity(1000); scroll.release(-speed.yVelocity, System.nanoTime()); drags = false } else if (n != null && e.actionMasked == MotionEvent.ACTION_UP) if (disc || n.go == null) toggle(n) else n.go.invoke() }
        }
        invalidate(); return true
    }
    private fun step(by: Int) {
        val to = lit + by
        if (to < 0) { lit = -1; field.requestFocus() } else if (to < flat.size) { lit = to; onDisc = onDisc && flat[to].first.kids.isNotEmpty(); val y = to * ROW; val view = height - HEAD; if (y < scroll.at) scroll.glide(y) else if (y + ROW > scroll.at + view) scroll.glide(y + ROW - view); (parent as? Page)?.pages?.requestFocus() } else end()
        invalidate()
    }
    /** While one of its rows is stood on, or none: down goes in. */
    fun key(code: Int, e: KeyEvent): Boolean {
        val n = flat.getOrNull(lit)?.first
        when (code) {
            KeyEvent.KEYCODE_DPAD_DOWN -> step(1); KeyEvent.KEYCODE_DPAD_UP -> if (lit < 0) out() else step(-1)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (n?.kids?.isNotEmpty() == true) onDisc = true; KeyEvent.KEYCODE_DPAD_RIGHT -> onDisc = false
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (n != null && e.repeatCount == 0) if (onDisc || n.go == null) toggle(n) else n.go.invoke() }
            else -> { if (e.unicodeChar < 32) return false; lit = -1; field.requestFocus(); return field.dispatchKeyEvent(e) }
        }
        invalidate(); return true
    }

    companion object {
        const val ROW = 88f; const val HEAD = 74f
        private val name = Look.text(31.7f, Look.regular, 0); private val count = Look.text(27.7f, Look.regular, 0, Paint.Align.RIGHT)
        private fun icon(r: Role) = when (r) { Role.INBOX -> "tray"; Role.DRAFTS -> "pencil-simple"; Role.SENT -> "paper-plane-right"; Role.OUT -> "paper-plane-tilt"; Role.ARCHIVE -> "archive"; Role.TRASH -> "trash"; else -> "folder" }
        /** The folders of one mailbox, those within another under it. [go] null: it can't be chosen. */
        fun of(l: List<Shelved>, now: Long?, go: (Shelved) -> (() -> Unit)?): List<Node> {
            val paths = l.map { it.path }.toSet()
            fun up(f: Shelved): String? { var p = f.path; while (f.mark in p) { p = p.substringBeforeLast(f.mark); if (p in paths) return p }; return null }
            val under = l.groupBy(::up)
            // What lies in the inbox at the server stands beside it, as the others do.
            val inbox = l.firstOrNull { it.role == Role.INBOX }?.path
            fun node(f: Shelved): Node = Node("f${f.id}", icon(f.role), title(f), if (f.path == inbox) emptyList() else under[f.path].orEmpty().map(::node), f.id == now, if (f.role == Role.DRAFTS || f.role == Role.OUT) 0 else f.fresh, if (f.opens) go(f) else null)
            return (under[null].orEmpty() + if (inbox != null) under[inbox].orEmpty() else emptyList()).sortedBy { it.role }.map(::node)
        }
        fun title(f: Shelved) = when (f.role) { Role.INBOX -> "Inbox"; Role.SENT -> "Sent"; Role.TRASH -> "Trash"; Role.DRAFTS -> "Drafts"; Role.JUNK -> "Junk"; Role.OUT -> "Outbox"; else -> f.name }
    }
}

/** Where to put it. */
class ShelfPage(context: Context, private val box: Long, private val name: String, private val now: Long, private val got: (Shelved) -> Unit) : Page(context) {
    private val tree = Tree(context) { }
    init { tree.end = { if (foot.enter()) { tree.leave(); pages.requestFocus() } }; put(tree, 0, TOP.toInt(), W.toInt(), (FOOT - TOP).toInt()); foot.set { start = Foot.Start.BACK; onStart = { pages.back() } } }
    override fun came() {
        Desk.work.execute { val l = Letters.of(context).folders(box).filter { it.role != Role.OUT && it.role != Role.DRAFTS }; post { tree.show(Tree.of(l, now) { f -> if (f.id == now) null else ({ pages.pop(); got(f) }) }) } }
        tree.field.requestFocus()
    }
    override fun onDraw(c: Canvas) { fill.color = colors.surface; c.drawRect(0f, 0f, W, H, fill); title(c, name) }
    override fun lift(px: Int) { super.lift(px); tree.layoutParams = (tree.layoutParams as LayoutParams).apply { height = (FOOT - TOP - px).toInt() } }
    override fun key(code: Int, e: KeyEvent): Boolean {
        if (foot.lit >= 0) { when (code) { KeyEvent.KEYCODE_DPAD_UP -> { foot.light(-1); tree.key(KeyEvent.KEYCODE_DPAD_DOWN, e) }; KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) foot.click() }; return true }
        return tree.key(code, e)
    }
    override fun restyle() { super.restyle(); tree.restyle() }
}
