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

/** Where one writes: no line and no frame, the accent's cursor, a light slanted hint. */
class Field(context: Context, hint: String, size: Float = 32f, private val changed: (String) -> Unit = {}) : EditText(context) {
    /** Enter; true when that is all it does. */
    var enter: () -> Boolean = { false }
    /** An arrow that has nowhere left to go in here. */
    var way: ((Int) -> Boolean)? = null
    var wired = false
    /** Backspace with nothing left to take away in here. */
    var bare: (() -> Unit)? = null
    /** The cursor stands elsewhere now. */
    var moved: (() -> Unit)? = null
    override fun onSelectionChanged(a: Int, b: Int) { super.onSelectionChanged(a, b); if (isAttachedToWindow) moved?.invoke() }
    /** It tells nobody of what is put in while it is being made. */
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
        var p = parent; while (p != null && p !is Pages) p = p.parent
        (p as? Pages)?.board(data.getInt("tall"), data.getLong("start")); return true
    }
    fun hint(words: String) { hint = SpannableString(words).apply { setSpan(TypefaceSpan(Look.italic), 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE) } }
    /** Written in the ink of the page, not in black. */
    var plain = false
        set(on) { field = on; restyle() }
    fun restyle() { val c = Look.colors(context); val bright = c.bright; setTextColor(if (bright && !plain) android.graphics.Color.BLACK else c.text); setHintTextColor(if (bright) 0xFF7B7B7B.toInt() else c.second) }
    /** Its text, without telling the listener. */
    fun fill(words: String) { val was = quiet; quiet = true; setText(words); setSelection(text.length); quiet = was }

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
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
        // The trackpad's click has nothing to press in here.
        if (code == KeyEvent.KEYCODE_DPAD_CENTER) return false
        return super.onKeyDown(code, e)
    }
}
