package dev.tenshell.calc

import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import dev.tenshell.kit.Act
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Held
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** The calculator: the sum, the paper with earlier sums that pulls down over it, and three key panes side by side. */
class KeyFace(page: CalcPage) : Face(page) {
    private class Key(val name: String, val col: Int, val row: Int, val cols: Int, val rows: Int, val ink: Int, val lit: Int) {
        val x0 get() = if (col == 4) 559f else col * 140f
        val x1 get() = x0 + if (cols == 2) 270f else 130f
        val y0 get() = row * ROW
        val y1 get() = y0 + rows * ROW - 10f
    }

    private val sum = Sum(page.point).apply {
        val k = page.kept
        radians = k.getBoolean("radians", false); memory = k.getString("memory", null)?.toDoubleOrNull(); answer = k.getString("answer", null)?.toDoubleOrNull() ?: 0.0
        past = (k.getString("past", null) ?: "").lines().mapNotNull { l -> val (s, v) = l.split('\t').takeIf { it.size == 2 } ?: return@mapNotNull null; v.toDoubleOrNull()?.let { Sum.Past(s, it) } }
        refused = ::flash; startingOver = { old = line; oldShown = if (done) shown else ""; fresh.set(0f); fresh.go(1f, 400f, ease = Glide::outQuart) }
    }
    override fun save(e: SharedPreferences.Editor) {
        e.putBoolean("radians", sum.radians).putString("memory", sum.memory?.toString()).putString("answer", sum.answer.toString()).putString("past", sum.past.joinToString("\n") { it.sum + "\t" + it.value })
    }

    private var pane = 2
    private var more = false
    private val slide = Glide { page.invalidate() }     // the panes' offset
    private val fold = Glide { page.invalidate() }      // the paper, 1 when open
    private val fresh = Glide(1f) { page.invalidate() } // a new sum replacing a result
    private val red = Glide { page.invalidate() }
    private var old = ""; private var oldShown = ""
    private val list = Scroll()
    private var side = 0f                               // how far a long sum is scrolled back
    private var lit: Pair<Int, Int>? = null             // the key with trackpad focus, as column and row
    private var litPast = -1

    private fun flash() { red.set(0f); red.go(.5f, 40f) { red.go(0f, 40f) } }
    private fun open(on: Boolean) { litPast = -1; if (on && fold.at == 0f) { list.end = max(0f, sum.past.size * PAST - PAPER); list.to(list.end) }; fold.go(if (on) 1f else 0f, 400f, ease = Glide::outQuart) }
    private val deep get() = PAPER * fold.at
    private val high get() = SCREEN - (SCREEN - 109f) * fold.at
    private val keysTop get() = PAGE + deep + high + 20f

    private fun keys(at: Int): List<Key> = made.getOrPut(at * 2 + if (at == 1 && more) 1 else 0) { buildList {
        val rows = if (at == 0) TRIG else if (at == 2) DIGITS else if (more) MORE else FUNCTIONS
        for ((r, row) in rows.withIndex()) for ((c, k) in row.withIndex()) {
            if (c > 0 && row[c - 1] == k) continue
            val light = at == 2 && k[0] in "0123456789." || at == 1 && more && k in LIGHTER
            add(if (k in MEMORY) Key(k, c, r, 1, 1, TEAL, TEAL_LIT) else Key(k, c, r, if (row.getOrNull(c + 1) == k) 2 else 1, 1, if (light) 0xFF282828.toInt() else 0xFF1B1B1B.toInt(), if (light) 0xFF484848.toInt() else 0xFF3D3D3D.toInt()))
        }
        add(Key("C", 4, 0, 1, 1, 0xFFFF3333.toInt(), 0xFFFF8A8A.toInt())); add(Key("⌫", 4, 1, 1, 1, TEAL, TEAL_LIT)); add(Key("=", 4, 2, 1, 2, TEAL, TEAL_LIT))
    } }
    private val made = HashMap<Int, List<Key>>()
    private fun keyAt(col: Int, row: Int) = keys(pane).firstOrNull { col in it.col until it.col + it.cols && row in it.row until it.row + it.rows }

    private fun tap(k: String) {
        page.click(); side = 0f
        if (fold.to > 0f) open(false)
        when (k) { "FN" -> more = !more; "deg" -> sum.press("deg/rad"); else -> { val was = sum.error; sum.press(k); if (sum.error && !was) flash() } }
        page.invalidate()
    }

    // ---- Drawing

    private val words = Look.text(44f, Look.regular, 0, Paint.Align.RIGHT)
    private val grey = Look.text(28f, Look.regular, 0xFF8A8A8A.toInt(), Paint.Align.RIGHT)
    private val small = Look.text(26f, Look.regular, Color.WHITE)
    private val angle = Look.text(26f, Look.italic, 0xFF8A8A8A.toInt())
    private val face = Look.text(60f, Look.semibold, Color.WHITE)
    private val veil = Paint().apply { shader = LinearGradient(25f, 0f, 105f, 0f, Color.BLACK, 0, Shader.TileMode.CLAMP) }

    override fun draw(c: Canvas) {
        if (list.moving) { list.step(System.nanoTime()); page.postInvalidateOnAnimation() }
        val top = keysTop
        for (i in 0..2) {
            val x = 15.5f + (i - pane) * 720f + slide.at; if (x <= -700f || x >= 720f) continue
            c.save(); c.translate(x, top); for (k in keys(i)) key(c, k, i); c.restore()
        }
        for (i in 0..2) { p.color = if (i == pane) 0xFFE5E5E5.toInt() else 0x99E5E5E5.toInt(); c.drawCircle(336f + i * 24f, top + 4 * ROW + 5f, 7f, p) }
        if (fold.at > 0f) { p.color = Color.argb((.5f * 255 * fold.at).toInt(), 0, 0, 0); c.drawRect(0f, top - 20f, 720f, 720f, p) }
        paper(c)
    }

    private fun key(c: Canvas, k: Key, at: Int) {
        val on = k === pressed
        p.color = if (on) k.lit else k.ink; c.drawRect(k.x0, k.y0, k.x1, k.y1, p)
        if (at == pane && lit != null && k.col <= lit!!.first && lit!!.first < k.col + k.cols && lit!!.second in k.row until k.row + k.rows) {
            p.style = Paint.Style.STROKE; p.strokeWidth = 5f; p.color = 0xFF00A8DF.toInt(); c.drawRect(k.x0 + 2.5f, k.y0 + 2.5f, k.x1 - 2.5f, k.y1 - 2.5f, p); p.style = Paint.Style.FILL
        }
        sign(c, if (k.name == "deg" && sum.radians) "rad" else k.name, (k.x0 + k.x1) / 2, (k.y0 + k.y1) / 2)
    }

    private fun sign(c: Canvas, k: String, x: Float, y: Float) {
        p.color = Color.WHITE
        fun bar(w: Float, h: Float, dy: Float = 0f, turn: Float = 0f) { c.save(); c.rotate(turn, x, y); c.drawRect(x - w / 2, y + dy - h / 2, x + w / 2, y + dy + h / 2, p); c.restore() }
        when (k) {
            "+" -> { bar(26f, 5f); bar(5f, 26f) }
            "−" -> bar(26f, 5f)
            "×" -> { bar(30f, 5f, turn = 45f); bar(30f, 5f, turn = -45f) }
            "÷" -> { bar(26f, 5f); c.drawCircle(x, y - 12f, 4f, p); c.drawCircle(x, y + 12f, 4f, p) }
            "=" -> { bar(26f, 5f, -5f); bar(26f, 5f, 5f) }
            "⌫" -> { p.strokeWidth = 4.5f; c.drawLine(x - 17f, y, x + 20f, y, p); p.strokeCap = Paint.Cap.ROUND; c.drawLine(x - 18f, y, x - 8f, y - 8.5f, p); c.drawLine(x - 18f, y, x - 8f, y + 8.5f, p); p.strokeCap = Paint.Cap.BUTT }
            else -> {
                val (pre, base, raised) = FACES[k] ?: Triple("", if (k == ".") "${page.point}" else k, "")
                val size = if (k.length == 1 && k[0] in "0123456789.") 60f else if (k == "C" || k == "FN") 44f else 38f
                if (k == "." && page.point == '.') { c.drawRoundRect(x - 4.5f, y - 4.5f, x + 4.5f, y + 4.5f, 1.5f, 1.5f, p); return }
                face.textSize = size * .62f; val a = face.measureText(pre); val b = face.measureText(raised); face.textSize = size; val w = face.measureText(base)
                var at = x - (a + b + w) / 2; val low = y + size * .345f
                face.textSize = size * .62f; c.drawText(pre, at, low - size * .36f, face); at += a
                face.textSize = size; c.drawText(base, at, low, face); at += w
                face.textSize = size * .62f; c.drawText(raised, at, low - size * .36f, face)
            }
        }
    }

    private fun paper(c: Canvas) {
        val y0 = PAGE; val y1 = PAGE + deep; val y2 = y1 + high
        p.color = Color.BLACK; c.drawRect(10f, y0, 710f, y2, p)
        if (fold.at > 0f) {
            c.save(); c.clipRect(10f, y0, 710f, y1); c.translate(0f, y1 - PAPER)
            p.color = 0xFF141414.toInt(); for (i in 1..3) c.drawRect(10f, i * PAST - 2, 710f, i * PAST.toFloat(), p)
            val lead = max(0f, PAPER - sum.past.size * PAST)
            for ((n, e) in sum.past.withIndex()) {
                val y = lead + n * PAST - list.at; if (y < -PAST || y > PAPER) continue
                if (n == litPast || n == downPast) { p.color = if (n == litPast) Look.FOCUS else 0xFF0B2A38.toInt(); c.drawRect(12f, y, 708f, y + PAST - 2, p) }
                grey.color = if (n == litPast) Color.WHITE else 0xFF8A8A8A.toInt(); c.drawText(tail(e.sum + "=", 670f), 690f, y + 38f, grey)
                words.textSize = 36f; words.color = Color.WHITE; words.typeface = Look.regular; c.drawText(sum.write(e.value), 690f, y + 88f, words)
            }
            c.restore()
        }
        val seen = (1 - 2 * fold.at).coerceIn(0f, 1f)
        c.save(); c.clipRect(10f, y1, 710f, y2)
        if (seen > 0f) {
            if (fresh.at < 1f) entry(c, y1 - 150f * fresh.at, old, oldShown, seen, true)
            entry(c, y1 + 150f * (1 - fresh.at), sum.line, if (sum.done) sum.shown else "", seen * fresh.at, sum.done)
            small.alpha = (seen * 255).toInt(); angle.alpha = small.alpha
            sum.memory?.let { c.drawText("M = " + sum.write(it), 26f, y1 + 30f, small) }
            c.drawText(if (sum.radians) "Radians" else "Degrees", 26f, y2 - 18f, angle)
        }
        if (fold.at == 1f) { val ink = if (sum.past.isEmpty()) 0xFF8A8A8A.toInt() else Color.WHITE; if (litPast == TRASH) { p.color = Look.FOCUS; c.drawRect(12f, y1 + 2, 160f, y2 - 2, p) }; Look.icon(c, "trash-fill", 46f, y1 + high / 2, 38f, ink); small.color = ink; small.alpha = 255; c.drawText("Clear", 74f, y1 + high / 2 + 9f, small); small.color = Color.WHITE }
        p.color = if (litPast == GRIP) 0xFF00A8DF.toInt() else 0xFF555555.toInt(); for (i in 0..2) c.drawRect(341.5f, y2 - 10f - i * 8f, 378.5f, y2 - 8f - i * 8f, p)
        c.restore()
        p.style = Paint.Style.STROKE; p.strokeWidth = 2f; p.color = 0x26858585; c.drawRect(11f, y0 + 1, 709f, y2 - 1, p); p.style = Paint.Style.FILL
        if (red.at > 0f) { p.color = Color.argb((red.at * 255).toInt(), 255, 0, 0); c.drawRect(10f, y0, 710f, y2, p) }
    }

    private fun tail(s: String, room: Float) = android.text.TextUtils.ellipsize(s, grey, room, android.text.TextUtils.TruncateAt.START).toString()

    private fun entry(c: Canvas, y: Float, line: String, shown: String, alpha: Float, grey: Boolean) {
        words.typeface = Look.regular; words.textSize = 44f; words.color = if (grey) 0xFF8A8A8A.toInt() else Color.WHITE; words.alpha = (alpha * 255).toInt()
        val over = max(0f, words.measureText(line) - 670f); side = side.coerceIn(0f, over)
        c.save(); c.clipRect(25f, y, 695f, y + high); c.drawText(line, 695f + side, y + 62f, words); c.restore()
        if (over - side > 1f) c.drawRect(25f, y + 20f, 105f, y + 78f, veil)
        if (shown.isEmpty()) return
        words.typeface = Look.semibold; words.textSize = if (shown == Sum.ERROR) 36f else 48f; words.color = if (shown == Sum.ERROR) 0xFFFF5151.toInt() else 0xFF00A8DF.toInt(); words.alpha = (alpha * 255).toInt()
        val w = words.measureText(shown); if (w > 545f) words.textSize *= 545f / w
        c.drawText(shown, 695f, y + high - 40f, words)
    }

    // ---- Touch

    private var pressed: Key? = null
    private var downPast = -1
    private var x0 = 0f; private var y0 = 0f; private var last = 0f; private var from = 0f
    private var way = NONE; private var began = NONE
    private val speed = VelocityTracker.obtain()
    private val again = object : Runnable { override fun run() { if (pressed?.name == "⌫") { tap("⌫"); page.postDelayed(this, 100) } } }

    private fun pastAt(y: Float): Int { val n = ((y - PAGE - max(0f, PAPER - sum.past.size * PAST) + list.at) / PAST).let { kotlin.math.floor(it).toInt() }; return if (fold.at == 1f && y < PAGE + PAPER && n in sum.past.indices) n else -1 }

    override fun touch(e: MotionEvent) {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear(); speed.addMovement(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lit = null; litPast = -1; x0 = e.x; y0 = e.y; way = NONE; pressed = null
                began = if (e.y >= keysTop - 10f) KEYS else if (e.y < PAGE + deep) LIST else PAPER_WAY
                if (began == KEYS && fold.at == 0f) {
                    if (slide.moving) { slide.stop(); way = KEYS; x0 -= slide.at }
                    else { val x = e.x - 15.5f; val y = e.y - keysTop; pressed = keys(pane).firstOrNull { x >= it.x0 - 5 && x < it.x1 + 5 && y >= it.y0 - 5 && y < it.y1 + 5 }; if (pressed?.name == "⌫") page.postDelayed(again, 500) }
                }
                if (began == LIST) { if (list.moving) way = LIST; list.grab(); last = e.y; downPast = if (way == NONE) pastAt(e.y) else -1 }
                from = if (began == PAPER_WAY) { fold.stop(); fold.at } else side
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.x - x0; val dy = e.y - y0
                if (way == NONE && max(abs(dx), abs(dy)) > 14f) {
                    way = when (began) { KEYS -> if (fold.at == 0f && abs(dx) > abs(dy)) KEYS else OFF; LIST -> if (abs(dy) > abs(dx)) LIST else OFF; else -> if (abs(dy) >= abs(dx)) PAPER_WAY else { from = side; SIDE } }
                    if (way == PAPER_WAY && fold.at == 0f) { list.end = max(0f, sum.past.size * PAST - PAPER); list.to(list.end) }
                    if (way != OFF) { cancel(); x0 = e.x; y0 = e.y; last = e.y }
                }
                when (way) {
                    // The first and last panes move a little and stop.
                    KEYS -> slide.set((e.x - x0).coerceIn(if (pane == 2) -150f else -720f, if (pane == 0) 150f else 720f))
                    PAPER_WAY -> fold.set((from + (e.y - y0) / PAPER).coerceIn(0f, 1f))
                    LIST -> { list.drag(e.y - last); last = e.y }
                    SIDE -> side = from + e.x - x0
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val up = e.actionMasked == MotionEvent.ACTION_UP; val k = pressed; val n = downPast; speed.computeCurrentVelocity(1000); cancel()
                when (way) {
                    KEYS -> go(pane + if (slide.at < -100f || speed.xVelocity < -900f && slide.at < 0) 1 else if (slide.at > 100f || speed.xVelocity > 900f && slide.at > 0) -1 else 0)
                    PAPER_WAY -> { val v = speed.yVelocity; val moved = (fold.at - from) * PAPER; open(if (v > 500f) true else if (v < -500f) false else if (moved > 70f) true else if (moved < -70f) false else from > .5f) }
                    LIST -> list.release(-speed.yVelocity, System.nanoTime())
                    SIDE, OFF -> if (began == PAPER_WAY) open(fold.to > .5f)
                    NONE -> if (up) when {
                        began == KEYS && fold.at > 0f -> open(false)
                        k != null -> tap(k.name)
                        n >= 0 -> take(n)
                        began == PAPER_WAY && fold.at == 1f && x0 < 180f -> empty()
                        began == PAPER_WAY -> open(from < .5f)
                    } else if (began == PAPER_WAY) open(from > .5f)
                }
            }
        }
    }
    override fun cancel() { page.removeCallbacks(again); pressed = null; downPast = -1 }
    private fun take(n: Int) { page.click(); sum.recall(sum.past[n].value); open(false) }
    private fun empty() { if (sum.past.isNotEmpty()) { page.click(); sum.clearAll(); open(false) } }

    private fun go(to: Int) {
        val n = to.coerceIn(0, 2)
        if (n == pane) slide.go(0f, 250f, ease = { if (it >= 1f) 1f else 1 - Math.pow(2.0, -10.0 * it).toFloat() })
        else { slide.set(slide.at + (n - pane) * 720f); pane = n; slide.go(0f, 500f, ease = { val r = 1 - it; 1 - r * r * r * r * r }) }
    }

    // ---- Menus

    override fun acts() = listOf(Act("Copy", "copy", on = !sum.error) { page.copy(plain) }, Act("Paste", "clipboard-text", on = page.pastes) { if (!sum.paste(page.pasted)) flash(); page.invalidate() },
        Act("Undo", "arrow-counter-clockwise", on = sum.undoable) { sum.undo(); page.invalidate() },
        Act(if (sum.radians) "Use Degrees" else "Use Radians", "arrows-left-right") { tap("deg") },
        Act(if (fold.to > 0f) "Hide Earlier Sums" else "Earlier Sums", "clock") { open(fold.to == 0f) },
        Act("Clear Earlier Sums", "trash", on = sum.past.isNotEmpty(), last = true) { sum.clearAll(); open(false) })
    private val plain get() = if (sum.done) sum.shown else sum.line

    override fun held(x: Float, y: Float): Held? {
        val n = pastAt(y); if (n >= 0) return about(sum.past[n])
        if (y < PAGE + deep || y > keysTop - 20f || fold.at > 0f) return null
        return Held(plain, if (sum.done && !sum.error) sum.line else "", acts().take(3))
    }
    private fun about(e: Sum.Past) = Held(sum.write(e.value), e.sum, listOf(Act("Copy Answer", "copy") { page.copy(sum.write(e.value)) }, Act("Copy Expression", "copy") { page.copy(e.sum) }, Act("Delete", "trash", last = true) { sum.forget(e); list.end = max(0f, sum.past.size * PAST - PAPER); list.to(min(list.at, list.end)); page.invalidate() }))

    // ---- Keys

    override fun enter() { lit = null; litPast = GRIP }
    override fun left() { cancel(); lit = null; litPast = -1 }
    override fun back(): Boolean { if (fold.to == 0f) return false; open(false); return true }

    override fun key(code: Int, e: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> return move(0, -1); KeyEvent.KEYCODE_DPAD_DOWN -> return move(0, 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> return move(-1, 0); KeyEvent.KEYCODE_DPAD_RIGHT -> return move(1, 0)
            KeyEvent.KEYCODE_DPAD_CENTER -> {
                if (e.repeatCount == 1 && litPast >= 0 && litPast in sum.past.indices) page.pages.menu.open(about(sum.past[litPast]), acts())
                if (e.repeatCount > 0) return true
                val l = lit
                when { litPast == GRIP -> open(fold.to == 0f); litPast == TRASH -> empty(); litPast >= 0 -> take(litPast); l != null -> keyAt(l.first, l.second)?.let { tap(it.name) }; else -> lit = 1 to 1 }
                return true
            }
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (e.repeatCount == 0) typed("="); return true }
            KeyEvent.KEYCODE_DEL -> { typed(if (e.isShiftPressed) "C" else "⌫"); return true }
        }
        typed(when (val s = page.sign(code, e) ?: return false) { '-' -> "−"; '*' -> "×"; '/' -> "÷"; '^' -> "xʸ"; ',' -> "."; else -> "$s" })
        return true
    }
    private fun typed(k: String) { lit = null; litPast = -1; tap(k) }

    private fun move(dx: Int, dy: Int): Boolean {
        if (fold.to > 0f) {
            val n = sum.past.size
            litPast = when {
                litPast == -1 -> if (n > 0) n - 1 else GRIP
                litPast == GRIP -> if (dy < 0 && n > 0) n - 1 else if (dx < 0) TRASH else GRIP
                litPast == TRASH -> if (dx > 0) GRIP else if (dy < 0 && n > 0) n - 1 else TRASH
                dy > 0 && litPast == n - 1 -> GRIP
                else -> (litPast + dy).coerceIn(0, n - 1)
            }
            if (litPast >= 0) { val y = litPast * PAST; if (y < list.at) list.glide(y) else if (y + PAST > list.at + PAPER) list.glide(y + PAST - PAPER) }
            return true
        }
        if (litPast == GRIP) { if (dy > 0) { litPast = -1; lit = 1 to 0 } else if (dy < 0) { litPast = -1; page.toTitle() }; return true }
        val l = lit ?: run { lit = 1 to 1; return true }; val k = keyAt(l.first, l.second) ?: return true
        val col = if (dx > 0) k.col + k.cols else if (dx < 0) k.col - 1 else l.first; val row = if (dy > 0) k.row + k.rows else if (dy < 0) k.row - 1 else l.second
        when {
            row < 0 -> { lit = null; litPast = GRIP }
            col > 4 -> if (pane < 2) { go(pane + 1); lit = 0 to row }
            col < 0 -> if (pane > 0) { go(pane - 1); lit = 4 to row }
            row <= 3 -> lit = col to row
        }
        return true
    }

    private companion object {
        const val PAGE = 136f; const val SCREEN = 174f; const val PAPER = 327f; const val PAST = 109f; const val ROW = 90.5f
        const val GRIP = -2; const val TRASH = -3
        const val NONE = 0; const val KEYS = 1; const val PAPER_WAY = 2; const val LIST = 3; const val SIDE = 4; const val OFF = 5
        const val TEAL = 0xFF0E4759.toInt(); const val TEAL_LIT = 0xFF37606D.toInt()
        val TRIG = listOf(listOf("sin", "cos", "tan", "deg"), listOf("sin⁻¹", "cos⁻¹", "tan⁻¹", "e"), listOf("sinh", "cosh", "tanh", "eˣ"), listOf("sinh⁻¹", "cosh⁻¹", "tanh⁻¹", "π"))
        val FUNCTIONS = listOf(listOf("FN", "M+", "MR", "MC"), listOf("√", "x⁻¹", "x²", "ans"), listOf("int", "log", "(", ")"), listOf("nPr", "10ˣ", "+/−", "%"))
        val MORE = listOf(listOf("FN", "M−", "MR", "MC"), listOf("ʸ√", "!", "xʸ", "ans"), listOf("dec", "ln", "(", ")"), listOf("nCr", "×10ʸ", "+/−", "%"))
        val DIGITS = listOf(listOf("7", "8", "9", "÷"), listOf("4", "5", "6", "×"), listOf("1", "2", "3", "−"), listOf("0", "0", ".", "+"))
        val MEMORY = setOf("FN", "M+", "MR", "MC")
        val LIGHTER = setOf("M−", "ʸ√", "!", "xʸ", "dec", "ln", "nCr", "×10ʸ")
        /** What a key shows: small raised text, the name, small raised text. */
        val FACES = mapOf("x²" to Triple("", "x", "2"), "x⁻¹" to Triple("", "x", "-1"), "sin⁻¹" to Triple("", "sin", "-1"), "cos⁻¹" to Triple("", "cos", "-1"), "tan⁻¹" to Triple("", "tan", "-1"), "sinh⁻¹" to Triple("", "sinh", "-1"), "cosh⁻¹" to Triple("", "cosh", "-1"),
            "tanh⁻¹" to Triple("", "tanh", "-1"), "eˣ" to Triple("", "e", "x"), "10ˣ" to Triple("", "10", "x"), "xʸ" to Triple("", "x", "y"), "ʸ√" to Triple("x", "√", ""), "×10ʸ" to Triple("", "x10", "x"), "!" to Triple("", "x!", ""),
            "ans" to Triple("", "Ans", ""), "int" to Triple("", "Int", ""), "dec" to Triple("", "Dec", ""), "+/−" to Triple("", "(−)", ""), "deg" to Triple("", "Deg", ""), "rad" to Triple("", "Rad", ""))
    }
}
