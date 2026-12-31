package dev.tenshell.kit

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.TypefaceSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import dev.tenshell.ui.Look

/** A text field with no underline or border, an accent cursor and a light italic hint. */
class Field(context: Context, hint: String, size: Float = 32f, private val changed: (String) -> Unit = {}) : EditText(context) {
    /** Called on Enter. Return true to stop further handling. */
    var enter: () -> Boolean = { false }
    /** Called for an arrow key when the cursor cannot move further that way. */
    var way: ((Int) -> Boolean)? = null
    var wired = false
    /** Called on Backspace when the field is empty. */
    var bare: (() -> Unit)? = null
    /** Called when the cursor or selection moves. */
    var moved: (() -> Unit)? = null
    override fun onSelectionChanged(a: Int, b: Int) {
        super.onSelectionChanged(a, b); if (!isAttachedToWindow) return
        moved?.invoke()
        // For a Shift and trackpad selection, show the toolbar after a short pause.
        removeCallbacks(offer); val bar = bar ?: return
        if (bar.mode == null) { if (bar.up) bar.close(); if (a != b && !held) postDelayed(offer, 400) }
    }
    private val from get() = minOf(selectionStart, selectionEnd); private val till get() = maxOf(selectionStart, selectionEnd)
    private val pages get(): Pages? { var p = parent; while (p != null && p !is Pages) p = p.parent; return p as? Pages }
    private val bar get() = pages?.edit
    /** True after a touch, until a key is pressed. */
    private var held = false
    override fun onTouchEvent(e: android.view.MotionEvent): Boolean { if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) { held = true; removeCallbacks(tapped) }
        // Show BlackBerry's cursor ring instead of Android's cursor handle.
        if (e.actionMasked == android.view.MotionEvent.ACTION_UP) { noDrop(); if (e.eventTime - e.downTime < 300) postDelayed(tapped, 330) }
        return super.onTouchEvent(e)
    }
    private val tapped = Runnable { if (isFocused && !hasSelection() && bar?.mode == null && text.isNotEmpty()) pages?.ring?.about(this) }
    private fun noDrop() = try { val editor = DROP.first.get(this); if (editor != null) DROP.second.setBoolean(editor, false) else Unit } catch (e: ReflectiveOperationException) {}
    /** The cursor's center in the window and its line height. */
    fun cursor(): FloatArray? {
        val l = layout ?: return null; val n = selectionStart.coerceAtLeast(0); val r = l.getLineForOffset(n); val at = IntArray(2); getLocationInWindow(at)
        return floatArrayOf(at[0] + totalPaddingLeft - scrollX + l.getPrimaryHorizontal(n), at[1] + totalPaddingTop - scrollY + (l.getLineTop(r) + l.getLineBottom(r)) / 2f, (l.getLineBottom(r) - l.getLineTop(r)).toFloat())
    }
    fun cursorTo(x: Float, y: Float) { val at = IntArray(2); getLocationInWindow(at); val n = getOffsetForPosition(x - at[0], y - at[1]); if (n != selectionStart) setSelection(n) }
    fun menu() = card(-1)
    /** Hides the toolbar and the cursor ring when focus is lost. */
    override fun onFocusChanged(has: Boolean, way: Int, from: android.graphics.Rect?) {
        super.onFocusChanged(has, way, from)
        if (!has) { removeCallbacks(offer); removeCallbacks(tapped); bar?.let { if (it.mode == null) it.close() }; pages?.ring?.go() }
    }
    private val offer = Runnable { if (isFocused && hasSelection()) card(-1) }
    /** Opens the toolbar for the selection or the cursor position. */
    private fun card(lit: Int) {
        val l = layout ?: return; val a = from; val b = till; val secret = transformationMethod is android.text.method.PasswordTransformationMethod
        val clip = context.getSystemService(android.content.ClipboardManager::class.java).hasPrimaryClip()
        val can = buildList { if (a != b && !secret) { add(android.R.id.cut); add(android.R.id.copy) }; if (clip) add(android.R.id.paste); if (a == b && text.isNotEmpty()) add(android.R.id.startSelectingText); if (text.isNotEmpty() && b - a < text.length) add(android.R.id.selectAll); if (a != b && !secret) add(android.R.id.shareText) }
        val at = IntArray(2); getLocationInWindow(at); val x = totalPaddingLeft - scrollX + at[0]; val y = totalPaddingTop - scrollY + at[1]; val r0 = l.getLineForOffset(a); val r1 = l.getLineForOffset(b)
        val x0 = if (r0 == r1) l.getPrimaryHorizontal(a) else 0f; val x1 = if (r0 == r1) l.getPrimaryHorizontal(b) else l.width.toFloat()
        val about = android.graphics.Rect(x + x0.toInt(), (y + l.getLineTop(r0)).coerceAtLeast(at[1]), x + x1.toInt(), (y + l.getLineBottom(r1)).coerceAtMost(at[1] + height))
        bar?.open(can, about, lit) { act(it) }
    }
    private fun act(id: Int) = when (id) {
        android.R.id.copy -> { val lit = bar?.lit ?: -1; copied { onTextContextMenuItem(id); if (hasSelection()) card(lit) } }
        android.R.id.startSelectingText -> { bar?.close(); word() }
        android.R.id.selectAll -> { selectAll(); removeCallbacks(offer); card(0) }
        else -> { bar?.close(); onTextContextMenuItem(id); Unit }
    }
    // Handle copy and cut here, because Android would clear the selection.
    override fun onTextContextMenuItem(id: Int): Boolean {
        if (id != android.R.id.copy && id != android.R.id.cut || !hasSelection()) return super.onTextContextMenuItem(id)
        val a = from; val b = till; val clip = android.content.ClipData.newPlainText(null, text.subSequence(a, b).toString())
        context.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(clip)
        if (id == android.R.id.cut) text.delete(a, b) else bar?.mode?.invalidate()
        return true
    }
    /** Selects the word at the cursor. */
    private fun word() {
        val s = text; var a = selectionStart; var b = a; while (a > 0 && !s[a - 1].isWhitespace()) a--; while (b < s.length && !s[b].isWhitespace()) b++
        if (a < b) { setSelection(a, b); removeCallbacks(offer); card(0) }
    }
    /** Flashes the selection green, as on a BlackBerry, then runs [then]. */
    fun copied(then: () -> Unit) { bar?.close(); highlightColor = 0x8000B900.toInt(); postDelayed({ highlightColor = 0x800092CC.toInt(); then() }, 250) }

    // On a long press, a frame shrinks onto the selected word.
    private val closing = Glide { invalidate() }
    private val frame = android.graphics.Paint()
    override fun performLongClick(x: Float, y: Float): Boolean { val done = super.performLongClick(x, y); if (hasSelection()) { closing.set(1f); closing.go(0f, 550f) }; return done }
    override fun onDraw(c: android.graphics.Canvas) {
        super.onDraw(c); val l = layout ?: return
        if (!hasSelection() || !isFocused) return
        val r0 = l.getLineForOffset(from); val r1 = l.getLineForOffset(till); val x0 = l.getPrimaryHorizontal(from); val x1 = l.getPrimaryHorizontal(till)
        c.save(); c.translate(totalPaddingLeft.toFloat(), totalPaddingTop.toFloat()); frame.color = Look.ACCENT
        // Draw each selection handle's stem over the full line height.
        if (isInTouchMode && bar?.mode != null) { c.drawRect(x0 - 1, l.getLineTop(r0).toFloat(), x0 + 1, l.getLineBottom(r0).toFloat(), frame); c.drawRect(x1 - 1, l.getLineTop(r1).toFloat(), x1 + 1, l.getLineBottom(r1).toFloat(), frame) }
        if (closing.at > 0f && r0 == r1) {
            val w = closing.at * 180f; val h = closing.at * 100f; val y0 = l.getLineTop(r0) - h; val y1 = l.getLineBottom(r0) + h
            frame.color = 0x330092CC; c.drawRect(x0 - w, y0, x1 + w, y1, frame); frame.color = 0x990092CC.toInt(); frame.style = android.graphics.Paint.Style.STROKE; frame.strokeWidth = 3f; c.drawRect(x0 - w, y0, x1 + w, y1, frame); frame.style = android.graphics.Paint.Style.FILL
        }
        c.restore()
    }
    /** True while text is set by code, so the change callback is not called. */
    private var quiet = true
    override fun onAttachedToWindow() { super.onAttachedToWindow(); quiet = false }
    init {
        background = null; setPadding(0, 0, 0, 0); includeFontPadding = false; gravity = Gravity.CENTER_VERTICAL
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, size); typeface = Look.regular; paint.hinting = android.graphics.Paint.HINTING_OFF; paint.isLinearText = true
        inputType = InputType.TYPE_CLASS_TEXT; imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        hint(hint); defaultFocusHighlightEnabled = false; highlightColor = 0x800092CC.toInt()
        textCursorDrawable = GradientDrawable().apply { setColor(Look.ACCENT); setSize(3, (size * 1.2f).toInt()) }
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable) { if (!quiet) changed(s.toString()) }
        })
        restyle()
    }
    override fun onPrivateIMECommand(action: String?, data: android.os.Bundle?): Boolean {
        if (action != Slide.BOARD || data == null) return super.onPrivateIMECommand(action, data)
        pages?.board(data.getInt("tall"), data.getLong("start")); return true
    }
    fun hint(words: String) { hint = SpannableString(words).apply { setSpan(TypefaceSpan(Look.italic), 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE) } }
    /** Uses the theme's text color instead of black. */
    var plain = false
        set(on) { field = on; restyle() }
    fun restyle() { val c = Look.colors(context); val bright = c.bright; setTextColor(if (bright && !plain) android.graphics.Color.BLACK else c.text); setHintTextColor(if (bright) 0xFF7B7B7B.toInt() else c.second) }
    /** Sets the text without calling the change callback. */
    fun fill(words: String) { val was = quiet; quiet = true; setText(words); setSelection(text.length); quiet = was }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        held = false
        if (code == KeyEvent.KEYCODE_ENTER && !e.isShiftPressed && enter()) return true
        if (code == KeyEvent.KEYCODE_DEL && text.isEmpty()) bare?.let { it(); return true }
        val w = way
        if (w != null && !e.isShiftPressed && layout != null && selectionStart == selectionEnd) {
            val row = layout.getLineForOffset(selectionStart.coerceAtLeast(0))
            val out = when (code) {
                KeyEvent.KEYCODE_DPAD_UP -> row == 0
                KeyEvent.KEYCODE_DPAD_DOWN -> row == layout.lineCount - 1
                KeyEvent.KEYCODE_DPAD_LEFT -> selectionStart == 0
                KeyEvent.KEYCODE_DPAD_RIGHT -> selectionStart == text.length
                else -> false
            }
            if (out && w(code)) return true
        }
        // A trackpad click opens or focuses the toolbar.
        if (code == KeyEvent.KEYCODE_DPAD_CENTER) { val b = bar; if (b != null && e.repeatCount == 0) { if (b.up) b.enter() else card(0) }; return b != null }
        return super.onKeyDown(code, e)
    }

    private companion object {
        /** Android's internal flag for the cursor handle. */
        val DROP by lazy { val e = android.widget.TextView::class.java.getDeclaredField("mEditor").apply { isAccessible = true }; e to e.type.getDeclaredField("mInsertionControllerEnabled").apply { isAccessible = true } }
    }
}
