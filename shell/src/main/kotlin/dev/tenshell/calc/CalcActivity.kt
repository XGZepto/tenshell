package dev.tenshell.calc

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import dev.tenshell.kit.Act
import dev.tenshell.kit.AppActivity
import dev.tenshell.kit.Held
import dev.tenshell.kit.Page
import dev.tenshell.ui.Look
import java.text.DecimalFormatSymbols

/** The Calculator app. It is dark in both themes, as in BlackBerry 10. */
class CalcActivity : AppActivity() {
    private lateinit var page: CalcPage
    override fun attachBaseContext(c: Context) {
        super.attachBaseContext(c)
        applyOverrideConfiguration(Configuration().apply { fontScale = 0f; uiMode = Configuration.UI_MODE_NIGHT_YES })
    }
    override fun first() = CalcPage(this).also { page = it }
    override fun onPause() { super.onPause(); page.save() }
}

/** The calculator, the tip page and the converter under one segmented title. */
class CalcPage(context: Context) : Page(context) {
    val kept = context.getSharedPreferences("calc", 0)!!
    val point = DecimalFormatSymbols.getInstance().decimalSeparator
    private val faces = listOf(KeyFace(this), TipFace(this), TurnFace(this))
    private var tab = kept.getInt("tab", 0).coerceIn(0, 2)
    private val face get() = faces[tab]
    /** The title segment with trackpad focus. */
    private var lit = -1
    private var pressed = -1
    private val name = Look.text(28f, Look.semibold, 0, Paint.Align.CENTER)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init { foot.visibility = GONE }

    fun save() { kept.edit().putInt("tab", tab).also { e -> faces.forEach { it.save(e) } }.apply() }
    fun click() = playSoundEffect(SoundEffectConstants.CLICK)
    fun toTitle() { lit = tab; invalidate() }

    override fun onDraw(c: Canvas) {
        c.drawColor(0xFF121212.toInt())
        face.draw(c)
        head(c)
        for ((n, s) in NAMES.withIndex()) {
            val x = 10f + n * WIDE
            paint.color = when { n == lit -> Look.FOCUS; n == tab -> Color.BLACK; n == pressed -> 0x17FFFFFF; else -> 0 }
            c.drawRect(x, 50f, x + WIDE, 106f, paint)
            name.color = if (n == lit) Color.WHITE else if (n == tab) Look.ACCENT else colors.text
            c.drawText(s, x + WIDE / 2, 88f, name)
            if (n < 2 && n != tab && n + 1 != tab) { paint.color = 0x26FAFAFA; c.drawRect(x + WIDE - 1, 50f, x + WIDE, 106f, paint) }
        }
    }

    private fun turn(n: Int) { if (n == tab) return; face.left(); tab = n; click(); invalidate() }

    private var x0 = 0f; private var y0 = 0f; private var title = false; private var menus = false
    private val hold = Runnable {
        val h = face.held(x0, y0) ?: return@Runnable
        menus = true; face.cancel(); performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); pages.menu.hold(h, acts()); invalidate()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val up = e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            x0 = e.x; y0 = e.y; title = e.y < TOP; lit = -1; menus = false
            if (title) { pressed = if (e.y > BAR) ((e.x - 10f) / WIDE).toInt().coerceIn(0, 2) else -1; invalidate(); return true }
            if (face.held(x0, y0) != null) postDelayed(hold, 500)
        } else if (up || Math.hypot((e.x - x0).toDouble(), (e.y - y0).toDouble()) > 14) removeCallbacks(hold)
        if (menus) { if (up) { menus = false; pages.menu.let() } else pages.menu.finger(e.rawX, e.rawY); return true }
        if (title) { if (up) { val n = pressed; pressed = -1; if (n >= 0 && e.actionMasked == MotionEvent.ACTION_UP && e.y < TOP) turn(n); invalidate() }; return true }
        face.touch(e); invalidate()
        return true
    }

    override fun key(code: Int, e: KeyEvent): Boolean {
        val way = code - KeyEvent.KEYCODE_DPAD_UP
        if (lit >= 0) when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> { lit = (lit + if (way == 2) -1 else 1).coerceIn(0, 2); invalidate(); return true }
            KeyEvent.KEYCODE_DPAD_UP -> return true
            KeyEvent.KEYCODE_DPAD_DOWN -> { lit = -1; face.enter(); invalidate(); return true }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (e.repeatCount == 0) turn(lit); return true }
        }
        val done = face.key(code, e); if (done) { if (code !in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_CENTER) lit = -1; invalidate() }
        return done
    }
    override fun back() = face.back().also { invalidate() }
    override fun acts() = face.acts()
    override fun left() = face.left()

    fun copy(words: String) = clip.setPrimaryClip(ClipData.newPlainText("", words))
    val pasted get() = clip.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() ?: ""
    val pastes get() = clip.primaryClipDescription?.hasMimeType("text/*") == true
    private val clip = context.getSystemService(ClipboardManager::class.java)

    /** The digit or sign a key stands for. Digits and signs are the ones printed above the letters. */
    fun sign(code: Int, e: KeyEvent): Char? = when (code) {
        KeyEvent.KEYCODE_M, KeyEvent.KEYCODE_N, KeyEvent.KEYCODE_COMMA, KeyEvent.KEYCODE_PERIOD -> '.'
        else -> listOf(e.getUnicodeChar(0), e.getUnicodeChar(KeyEvent.META_ALT_ON)).map { it.toChar() }.firstOrNull { it in "0123456789+-*/()!.,%^=" }
    }

    private companion object { val NAMES = listOf("Calculator", "Tip", "Converter"); const val WIDE = 700f / 3 }
}

/** One of the three views below the title. */
abstract class Face(val page: CalcPage) {
    protected val p get() = page.paint
    abstract fun draw(c: Canvas)
    abstract fun touch(e: MotionEvent)
    abstract fun key(code: Int, e: KeyEvent): Boolean
    abstract fun save(e: android.content.SharedPreferences.Editor)
    open fun cancel() {}
    open fun enter() {}
    open fun left() {}
    open fun back() = false
    open fun acts(): List<Act> = emptyList()
    open fun held(x: Float, y: Float): Held? = null
}

/** A number field, typed with the digits printed on the letter keys. */
class Box(private val page: CalcPage, private val x: Float, private val y: Float, private val wide: Float, private val fits: Regex, var text: String) {
    private val ink = Look.text(36f, Look.regular, 0xFFFAFAFA.toInt())
    fun draw(c: Canvas, on: Boolean) {
        val p = page.paint
        p.color = 0xFF141414.toInt(); c.drawRoundRect(x, y, x + wide, y + 68f, 4f, 4f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = 3f; p.color = if (on) 0xFF00A8DF.toInt() else 0xFF434343.toInt(); c.drawRoundRect(x + 1.5f, y + 1.5f, x + wide - 1.5f, y + 66.5f, 4f, 4f, p); p.style = Paint.Style.FILL
        ink.color = if (text.isEmpty()) 0xFF8C8C8C.toInt() else 0xFFFAFAFA.toInt(); val words = text.ifEmpty { "0" }
        c.drawText(words, x + 16f, y + 47f, ink)
        if (on) { p.color = 0xFF00A8DF.toInt(); val at = x + 18f + if (text.isEmpty()) 0f else ink.measureText(text); if (android.os.SystemClock.uptimeMillis() / 530 % 2 == 0L) c.drawRect(at, y + 14f, at + 3f, y + 54f, p); page.postInvalidateDelayed(265) }
    }
    fun has(px: Float, py: Float) = px >= x && px < x + wide && py >= y && py < y + 68f
    fun put(s: String): Boolean { if (s.isNotEmpty() && !fits.matches(s)) return false; text = s; return true }
    val number get() = text.toDoubleOrNull() ?: 0.0
    fun key(code: Int, e: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_DEL) { text = if (e.isShiftPressed || e.repeatCount > 8) "" else text.dropLast(1); return true }
        val s = page.sign(code, e) ?: return false
        put(if (s == '-') if (text.startsWith("-")) text.drop(1) else "-$text" else text + s); return true
    }
}
