package dev.tenshell.typing

import android.view.KeyEvent

/** The field type: words with predictions, plain letters, numbers, dial pad, or none. */
enum class Kind { WORDS, LETTERS, FIGURES, DIAL, NONE }

/** One key press or release. [plain] and [alted] are its characters without and with Alt. */
class Key(val code: Int, val down: Boolean, val plain: Char, val alted: Char, val again: Boolean = false)

/** Active for the next key only, or until pressed again. */
enum class Hold { OFF, ONCE, LOCKED }

/** BlackBerry keyboard behavior. Windows and apps are handled by the [Host]. */
class Typist(private val host: Host) {
    interface Host {
        /** Replaces the [instead] characters before the cursor with [text]. */
        fun put(text: String, instead: Int = 0)
        /** Pinyin letters being typed, shown underlined at the cursor. */
        fun compose(text: String)
        /** Sends a key press to the app. */
        fun press(code: Int)
        /** Requests predictions for [word] after [before]. The result goes to [guessed], now or later. */
        fun guess(word: String, before: String?)
        /** Delivers the last requested prediction now. */
        fun settle() {}
        fun next(word: String): List<String>
        fun picks(letters: String): List<Pinyin.Pick>
        fun learn(before: String?, word: String)
        fun forget(word: String)
        /** Selects text with Shift and an arrow. 0 means Shift was released. */
        fun choose(code: Int) {}
        fun after(ms: Long, what: Runnable); fun never(what: Runnable)
        /** Something visible has changed. */
        fun changed()
        /** Alt and Enter switch to the next language. [done] is true when Alt is released. */
        fun language(done: Boolean)
    }

    var kind = Kind.NONE; private set
    var language = "en"
        set(l) { if (field != l) { field = l; drop(); compose("") } }
    /** The known text before the cursor. */
    var before = ""; private set
    private var capitals = false; private var each = false; private var inside = false; private var mends = true; private var learns = true

    var shift = Hold.OFF; private set
    var alt = Hold.OFF; private set
    private var shiftDown = false; private var altDown = false; private var shiftUsed = false; private var altUsed = false; private var choosing = false

    /** The word predictions, the highlighted one and the typed word. */
    var words: List<String> = emptyList(); private set
    var lit = -1; private set
    var typed = ""; private set
    var inBar = false; private set
    private var chose = false; private var correction: String? = null
    val chosen get() = chose && lit >= 0
    val corrects get() = correction != null
    /** A word the user chose to keep as typed. */
    private var spare = ""
    /** The last correction by Space, so that Backspace can undo it. */
    private var undo: Pair<String, String>? = null
    private var own = false // the space before the cursor was added automatically

    var accents: List<String> = emptyList(); private set
    var accent = 0; private set
    private var held = 0; private var heldChar = ' '

    var composing = ""; private set
    var picks: List<Pinyin.Pick> = emptyList(); private set
    var pick = 0; private set

    /** The open Sym page, numbered from 1, and the pressed key. */
    var page = 0; private set
    var pressed: Char? = null; private set
    private var symDown = false; private var symUsed = false
    private var choosesText = false

    /** A text field gains input focus. */
    fun begin(kind: Kind, before: String, capitals: Boolean, corrects: Boolean, learns: Boolean, each: Boolean = false, inside: Boolean = false) {
        stop(); this.kind = kind; this.before = before; this.capitals = capitals; this.each = each; this.inside = inside; mends = corrects; this.learns = learns
        words = emptyList(); forgetGuess(); composing = ""; picks = emptyList(); page = 0; pressed = null; symDown = false; spare = ""; undo = null; own = false; shift = Hold.OFF; alt = Hold.OFF; host.changed()
    }
    /**
     * The cursor moved or the app changed the text. Predictions appear only when typing. [inside] means
     * letters follow or text is selected.
     */
    fun moved(now: String, inside: Boolean = false) { if (now == before && inside == this.inside) return; before = now; this.inside = inside; undo = null; own = false; spare = ""; if (composing.isEmpty()) drop() }

    private val chinese get() = language == "zh" && kind == Kind.WORDS
    private val word get() = before.takeLastWhile { it.isLetter() || it == '\'' || it == '’' }
    private fun prior(skip: Int): String? = before.dropLast(skip).let { b -> if (b.trimEnd(' ').lastOrNull()?.let { it in ".!?\n" } != false) null else b.trimEnd().takeLastWhile { !it.isWhitespace() }.trim { !it.isLetterOrDigit() }.ifEmpty { null } }
    private val sentence get() = each && (before.isEmpty() || before.last().isWhitespace()) || capitals && Regex("(^|[.!?][\"”)]*\\s+|\\n\\s*)$").containsMatchIn(before)

    // ---- Keys

    /** Returns true if the key was handled. */
    fun key(k: Key): Boolean {
        if (kind == Kind.NONE) return false
        when (k.code) {
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> return modifier(k, true)
            KeyEvent.KEYCODE_ALT_LEFT -> return modifier(k, false)
            KeyEvent.KEYCODE_ALT_RIGHT -> return sym(k)
        }
        if (k.down) { if (shiftDown) shiftUsed = true; if (altDown) altUsed = true }
        if (page > 0) { if (onPage(k)) return true }
        if (accents.isNotEmpty() && onAccents(k)) return true
        if (shiftDown && !inBar && k.code in ARROWS) { if (k.down) { choosesText = true; undo = null; host.choose(k.code) }; return true }
        if (k.code == KeyEvent.KEYCODE_ENTER && altOn) { if (k.down && !k.again) { choosing = true; host.language(false) }; if (!altDown) { choosing = false; host.language(true); spend() }; return true }
        if (chinese && onChinese(k)) return true
        if (onBar(k)) return true
        return write(k)
    }

    private val shiftOn get() = shiftDown || shift != Hold.OFF
    private val altOn get() = altDown || alt != Hold.OFF
    private fun spend() { if (shift == Hold.ONCE || alt == Hold.ONCE) { if (shift == Hold.ONCE) shift = Hold.OFF; if (alt == Hold.ONCE) alt = Hold.OFF; host.changed() } }
    private fun turn(h: Hold) = when (h) { Hold.OFF -> Hold.ONCE; Hold.ONCE -> Hold.LOCKED; Hold.LOCKED -> Hold.OFF }

    private fun modifier(k: Key, isShift: Boolean): Boolean {
        if (k.again) return true
        if (k.down) { if (isShift) { shiftDown = true; shiftUsed = false } else { altDown = true; altUsed = false }; return true }
        if (isShift) { if (shiftDown && !shiftUsed) { shift = turn(shift); alt = Hold.OFF; host.changed() }; shiftDown = false; if (choosesText) { choosesText = false; host.choose(0) } }
        else { if (altDown && !altUsed) { alt = turn(alt); shift = Hold.OFF; host.changed() }; altDown = false; if (choosing) { choosing = false; host.language(true) } }
        return true
    }

    private fun write(k: Key): Boolean {
        val letter = k.code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z
        if (!k.down) { if (k.code == held) letGo(); return letter || k.code == KeyEvent.KEYCODE_SPACE || k.code !in PASSED && k.plain >= ' ' }
        when (k.code) {
            KeyEvent.KEYCODE_SPACE -> { space(k); return true }
            KeyEvent.KEYCODE_DEL -> return rub()
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> { if (kind == Kind.WORDS && composing.isEmpty()) keep(word, word.length); before = ""; drop(); undo = null; own = false; return false }
        }
        if (k.code in PASSED) { undo = null; return false }
        if (kind == Kind.FIGURES || kind == Kind.DIAL) {
            val c = if (letter) k.alted else if (altOn) k.alted else k.plain
            if (c < ' ') return false
            if (k.again && letter) return true
            if (c.isDigit() || c in if (kind == Kind.DIAL) "+*#(),;/-.N " else "+-.,/:") put(c.toString()); spend(); return true
        }
        if (letter && !altOn) {
            if (k.again) return true
            letGo(); accentsOff()
            heldChar = if (shiftOn || kind == Kind.WORDS && sentence) k.plain.uppercaseChar() else k.plain.lowercaseChar(); held = k.code
            put(heldChar.toString()); undo = null; own = false; spend()
            ask(); host.after(CAPITAL, capital); host.after(ACCENT, accented)
            return true
        }
        val c = if (altOn) k.alted else if (shiftOn && letter) k.plain.uppercaseChar() else k.plain
        if (c < ' ') return false
        if (k.again) return true
        sign(c.toString()); spend(); return true
    }

    /** A symbol from Alt or the Sym page. It ends the word unless it can be part of one. */
    private fun sign(s: String) {
        val c = s[0]
        if (c == '\'' || c == '’' || c.isLetter()) { put(s); undo = null; own = false; ask(); return }
        if (kind == Kind.WORDS && c in CLOSING) {
            if (own) { own = false; put(s, 1); drop(); undo = null; return }
            host.settle()
            val w = word; val better = if (chose && lit >= 0) words.getOrNull(lit) else correction
            if (w.isNotEmpty() && better != null && better != w) { put(better + s, w.length); keep(better, better.length + 1); undo = w to better + s; drop(); return }
            keep(w, w.length)
        }
        put(s); drop(); undo = null; own = false
    }

    private fun space(k: Key) {
        if (altOn) { if (!k.again && words.isNotEmpty()) { altUsed = true; lit = (lit + 1) % words.size; chose = true; host.changed() }; if (words.isEmpty() && !k.again) put(" "); if (!altDown) spend(); return }
        if (kind != Kind.WORDS) { put(" "); spend(); return }
        if (k.again) { put(" "); return }
        host.settle()
        val w = word
        if (chose && lit >= 0) { take(lit); return }
        // Two spaces make a full stop.
        if (w.isEmpty() && !own && before.length > 1 && before.last() == ' ' && before[before.length - 2].let { it.isLetterOrDigit() || it in ")\"'’”" } && doubled) { doubled = false; put(". ", 1); drop(); return }
        val better = correction
        if (w.isNotEmpty() && better != null && better != w) { put("$better ", w.length); keep(better, better.length + 1); undo = w to "$better "; follow(better) }
        else { put(" "); keep(w, w.length + 1); undo = null; if (w.isEmpty()) drop() else follow(w) }
        own = false; doubled = w.isNotEmpty() || before.length > 1 && before[before.length - 2].isLetterOrDigit(); spend()
    }
    private var doubled = false

    /** Backspace goes to the app. Right after a correction it restores the typed word. */
    private fun rub(): Boolean {
        letGo(); val u = undo; undo = null; own = false; doubled = false
        if (u != null && before.endsWith(u.second)) { spare = u.first; if (learns) host.forget(u.second.trimEnd()); put(u.first, u.second.length); ask(); return true }
        before = before.dropLast(1); if (kind == Kind.WORDS) ask(); return false
    }

    /** Learns the word together with the previous one. */
    private fun keep(w: String, back: Int) { if (learns && w.any { it.isLetter() }) host.learn(prior(back), w) }
    private fun put(s: String, instead: Int = 0) { before = (before.dropLast(instead) + s).takeLast(120); host.put(s, instead) }

    // ---- Long press

    private val capital = Runnable { if (held != 0 && heldChar.isLowerCase()) { heldChar = heldChar.uppercaseChar(); put(heldChar.toString(), 1); ask() } }
    private val accented = Runnable {
        if (held != 0) { val a = Accents.of(heldChar.lowercaseChar(), language); if (a.isNotEmpty()) { accents = a + a.map { if (it[0].isLetter() && it != "ß") if (it == "ÿ") "Ÿ" else it.uppercase() else "" }.filter { it.isNotEmpty() }; accent = 0; host.changed() } }
    }
    private fun letGo() { if (held != 0) { held = 0; host.never(capital); host.never(accented) } }
    private fun stop() { letGo(); accents = emptyList(); shiftDown = false; altDown = false; choosing = false }
    private fun accentsOff() { if (accents.isNotEmpty()) { accents = emptyList(); host.changed() } }

    private fun onAccents(k: Key): Boolean {
        if (k.again) return k.code !in ARROWS || step(k)
        if (!k.down) { if (k.code == held) { letGo(); return true }; return k.code in ARROWS || k.code == KeyEvent.KEYCODE_DPAD_CENTER || k.code == KeyEvent.KEYCODE_ENTER || k.code == KeyEvent.KEYCODE_SPACE }
        when (k.code) {
            in ARROWS -> return step(k)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_SPACE -> takeAccent(accent)
            KeyEvent.KEYCODE_BACK -> accentsOff()
            else -> { accentsOff(); return false }
        }
        return true
    }
    private fun step(k: Key): Boolean {
        val rows = Accents.rows(accents.size); var row = 0; var col = accent; while (col >= rows[row]) { col -= rows[row]; row++ }
        when (k.code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> accent = (accent - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> accent = (accent + 1).coerceAtMost(accents.size - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (row < rows.size - 1) accent = rows.take(row + 1).sum() + (col * rows[row + 1] / rows[row]).coerceAtMost(rows[row + 1] - 1)
            KeyEvent.KEYCODE_DPAD_UP -> if (row > 0) accent = rows.take(row - 1).sum() + (col * rows[row - 1] / rows[row]).coerceAtMost(rows[row - 1] - 1) else { accentsOff(); return true }
        }
        host.changed(); return true
    }
    fun takeAccent(n: Int) { val a = accents.getOrNull(n) ?: return; letGo(); accents = emptyList(); put(a, 1); ask(); host.changed() }

    // ---- Word predictions

    private fun ask() {
        correction = null
        val w = word
        if (kind != Kind.WORDS || chinese || inside || w.isEmpty() || w.all { !it.isLetter() }) { drop(); return }
        host.guess(w, prior(w.length))
    }
    /** The result of [Host.guess]. */
    fun guessed(w: String, all: List<String>, better: String?) {
        if (w != word || kind != Kind.WORDS || chinese) return
        correction = better.takeIf { mends && w != spare && it != w }; typed = w
        val list = if (correction == null && better != null) listOf(w) + all.filter { it != w } else all
        words = list.take(3); lit = if (correction != null) 0 else -1; inBar = false; chose = false; host.changed()
    }
    private fun forgetGuess() { typed = ""; correction = null; lit = -1; inBar = false; chose = false }
    private fun drop() { val was = words.isNotEmpty() || inBar; words = emptyList(); forgetGuess(); if (was) host.changed() }
    private fun follow(w: String) { forgetGuess(); words = host.next(w).take(3).map { if (sentence) Engine.cased("A", it) else it }; host.changed() }

    /** A tapped or clicked prediction is inserted, followed by a space. */
    fun take(n: Int) {
        val c = words.getOrNull(n) ?: return; val w = word; letGo()
        put("$c ", w.length); keep(c, c.length + 1); undo = null; own = true; doubled = false; follow(c)
    }

    private fun onBar(k: Key): Boolean {
        if (words.isEmpty()) return false
        if (!inBar) {
            if (k.code != KeyEvent.KEYCODE_DPAD_DOWN) return false
            if (k.down) { inBar = true; chose = true; lit = lit.coerceAtLeast(0); host.changed() }
            return true
        }
        when (k.code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (k.down) lit = (lit - 1).coerceAtLeast(0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (k.down) lit = (lit + 1).coerceAtMost(words.size - 1)
            KeyEvent.KEYCODE_DPAD_DOWN -> {}
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_BACK -> if (k.down) { inBar = false; chose = false; lit = if (correction != null) 0 else -1 }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> { if (k.down && !k.again) take(lit); return true }
            else -> { if (k.down) { inBar = false; if (k.code != KeyEvent.KEYCODE_SPACE) { chose = false; lit = if (correction != null) 0 else -1 }; host.changed() }; return false }
        }
        if (k.down) host.changed()
        return true
    }

    // ---- Chinese

    private fun compose(s: String) { if (s.isEmpty() && composing.isEmpty()) return; composing = s; picks = if (s.isEmpty()) emptyList() else host.picks(s); pick = 0; host.compose(s); host.changed() }
    fun takePick(n: Int) { val p = picks.getOrNull(n) ?: return; val rest = composing.drop(p.letters); host.compose(""); composing = ""; put(p.text); if (rest.isEmpty()) { picks = emptyList(); pick = 0; host.changed() } else compose(rest) }

    /** Inserts the pinyin letters as typed. */
    private fun plain() { val s = composing; if (s.isNotEmpty()) { compose(""); put(s) } }

    private fun onChinese(k: Key): Boolean {
        val letter = k.code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z
        if (letter && !altOn && !shiftOn) { if (k.down && !k.again) compose(composing + k.plain.lowercaseChar()); return true }
        if (composing.isEmpty()) return false
        if (!k.down) return true
        when (k.code) {
            KeyEvent.KEYCODE_DEL -> compose(composing.dropLast(1))
            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_DPAD_CENTER -> if (!k.again) { if (picks.isEmpty()) plain() else takePick(pick) }
            KeyEvent.KEYCODE_ENTER -> plain()
            KeyEvent.KEYCODE_BACK -> compose("")
            KeyEvent.KEYCODE_DPAD_LEFT -> { pick = (pick - 1).coerceAtLeast(0); host.changed() }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { pick = (pick + 1).coerceAtMost((picks.size - 1).coerceAtLeast(0)); host.changed() }
            KeyEvent.KEYCODE_DPAD_UP -> { pick = (pick - ROW).coerceAtLeast(0); host.changed() }
            KeyEvent.KEYCODE_DPAD_DOWN -> { pick = (pick + ROW).coerceAtMost((picks.size - 1).coerceAtLeast(0)); host.changed() }
            else -> {
                val c = if (altOn) k.alted else k.plain
                if (c in '1'..'5') { takePick(pick / ROW * ROW + (c - '1')); spend() } else if (c > ' ') { takePick(pick); plain(); sign(c.toString()); spend() } else return false
            }
        }
        return true
    }

    // ---- Sym page

    private fun sym(k: Key): Boolean {
        if (k.again) return true
        if (k.down) { symDown = true; symUsed = false; if (page == 0) { letGo(); accentsOff(); drop(); page = 1; host.changed() } else turnPage(true) }
        else { symDown = false; if (symUsed) closePage() }
        return true
    }
    /** Turns to the next page. After the last, closes if [orGo] is true, or else starts again. */
    fun turnPage(orGo: Boolean) { if (page < Symbols.count) page++ else if (orGo) { closePage(); return } else page = 1; host.changed() }
    fun closePage() { if (page != 0) { page = 0; pressed = null; host.changed() } }

    private fun onPage(k: Key): Boolean {
        val c = if (k.code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) k.plain.lowercaseChar() else if (k.plain == '$' || k.code == KeyEvent.KEYCODE_GRAVE) '$' else null
        if (c != null && Symbols.of(page, c) != null) {
            if (k.again) return true
            if (k.down) { pressed?.let { symbol(it, true) }; pressed = c; host.changed() } else if (pressed == c) symbol(c, symDown)
            return true
        }
        if (!k.down) return k.code == KeyEvent.KEYCODE_BACK
        if (k.code == KeyEvent.KEYCODE_BACK) { closePage(); return true }
        closePage(); return false
    }
    /** Inserts the key's symbol and closes the page unless [stay] is true. */
    fun symbol(c: Char, stay: Boolean) { val s = Symbols.of(page, c) ?: return; pressed = null; symUsed = true; sign(s); if (stay) host.changed() else closePage() }
    /** Backspace or Enter tapped on the Sym page, which stays open. */
    fun cell(code: Int) { if (!write(Key(code, true, '\u0000', '\u0000'))) host.press(code) }
    fun hold(c: Char?) { if (pressed != c) { pressed = c; host.changed() } }

    companion object {
        const val CAPITAL = 400L; const val ACCENT = 900L; const val ROW = 5
        private const val CLOSING = ".,!?;:)"
        private val ARROWS = KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT
        private val PASSED = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_CALL, KeyEvent.KEYCODE_ENDCALL, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_ESCAPE, KeyEvent.KEYCODE_FORWARD_DEL)
    }
}
