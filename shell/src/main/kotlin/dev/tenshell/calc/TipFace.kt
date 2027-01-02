package dev.tenshell.calc

import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import dev.tenshell.kit.Act
import dev.tenshell.kit.Held
import dev.tenshell.ui.Look
import java.text.NumberFormat
import kotlin.math.ceil

/** The tip page: what each person pays, then the bill, the tip and the number of people. */
class TipFace(page: CalcPage) : Face(page) {
    private val tip = Box(page, 10f, 396f, 340f, Regex("0|[1-9]\\d{0,2}"), page.kept.getString("tip", "") ?: "")
    private val people = Box(page, 370f, 396f, 340f, Regex("[1-9]\\d{0,2}"), page.kept.getString("people", "") ?: "")
    private val bill = Box(page, 10f, 516f, 700f, Regex("(0|[1-9]\\d{0,6})?(\\.\\d{0,2})?"), page.kept.getString("bill", "") ?: "")
    private val boxes = listOf(tip, people, bill)
    private var round = page.kept.getBoolean("round", false)
    /** The focused field, or 3 for the check box. */
    private var on = 2
    private var pressed = false

    override fun save(e: SharedPreferences.Editor) { e.putString("tip", tip.text).putString("people", people.text).putString("bill", bill.text).putBoolean("round", round) }

    private val count get() = people.text.toIntOrNull() ?: 1
    /** Rounded up, each person pays a whole number. */
    private val each get() = (bill.number * (1 + tip.number / 100) / count).let { if (round) ceil(it - 1e-9) else it }
    private val money = NumberFormat.getNumberInstance().apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }

    private val words = Look.text(28f, Look.regular, 0xFFFAFAFA.toInt())
    private val right = Look.text(28f, Look.regular, 0xFFFAFAFA.toInt(), Paint.Align.RIGHT)
    private val large = Look.text(32f, Look.semibold, 0xFFFAFAFA.toInt())
    private val total = Look.text(60f, Look.semibold, 0xFF00A8DF.toInt(), Paint.Align.RIGHT)

    private fun panel(c: Canvas, y0: Float, y1: Float) { p.color = 0xFF1E1E1E.toInt(); c.drawRect(10f, y0, 710f, y1, p) }

    override fun draw(c: Canvas) {
        panel(c, 136f, 242f)
        c.drawText("Tip/Person", 25f, 178f, words); c.drawText(money.format(each - bill.number / count), 695f, 178f, right)
        c.drawText("Total/Person", 25f, 223f, words); c.drawText(money.format(each), 695f, 223f, right)
        panel(c, 258f, 348f)
        c.drawText("Bill Total", 25f, 314f, large); c.drawText(money.format(each * count), 695f, 324f, total)
        c.drawText("Tip %", 10f, 386f, words); c.drawText("Number of People", 370f, 386f, words); c.drawText("The bill", 10f, 506f, words)
        for ((n, b) in boxes.withIndex()) b.draw(c, n == on)
        if (on == 3) { p.color = Look.FOCUS; c.drawRect(0f, 596f, 720f, 668f, p) } else if (pressed) { p.color = 0x17FFFFFF; c.drawRect(0f, 596f, 720f, 668f, p) }
        c.drawText("Round Upwards", 10f, 643f, large)
        p.color = if (round) Look.ACCENT else 0xFF141414.toInt(); c.drawRoundRect(658f, 608f, 706f, 656f, 4f, 4f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = if (round) Look.ACCENT else 0xFF8C8C8C.toInt(); c.drawRoundRect(659.5f, 609.5f, 704.5f, 654.5f, 4f, 4f, p); p.style = Paint.Style.FILL
        if (round) Look.icon(c, "check-bold", 682f, 632f, 38f, Color.WHITE)
    }

    private fun tick() { round = !round; page.click() }

    override fun touch(e: MotionEvent) {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = e.y in 590f..674f; val n = boxes.indexOfFirst { it.has(e.x, e.y) }; if (n >= 0) on = n else if (on == 3) on = 2 }
            MotionEvent.ACTION_MOVE -> if (e.y !in 580f..684f) pressed = false
            MotionEvent.ACTION_UP -> { if (pressed) tick(); pressed = false }
            MotionEvent.ACTION_CANCEL -> pressed = false
        }
    }
    override fun cancel() { pressed = false }
    override fun enter() { on = 0 }

    override fun key(code: Int, e: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> when (on) { 3 -> on = 2; 2 -> on = 0; else -> page.toTitle() }
            KeyEvent.KEYCODE_DPAD_DOWN -> on = if (on < 2) 2 else 3
            KeyEvent.KEYCODE_DPAD_LEFT -> if (on == 1) on = 0
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (on == 0) on = 1
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_SPACE -> if (on == 3 && e.repeatCount == 0) tick()
            KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) { if (on == 3) tick() else on = (on + 1) % 3 }
            else -> return (boxes.getOrNull(on) ?: return false).key(code, e)
        }
        return true
    }
    override fun acts(): List<Act> = listOf(Act("Copy Total", "copy") { page.copy(money.format(each * count)) },
        Act("Clear", "trash", on = boxes.any { it.text.isNotEmpty() }, last = true) { boxes.forEach { it.put("") }; page.invalidate() })
    override fun held(x: Float, y: Float) = if (y in 258f..348f) Held("Bill Total", money.format(each * count), acts().take(1)) else null
}
