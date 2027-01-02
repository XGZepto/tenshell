package dev.tenshell.typing

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.inputmethodservice.InputMethodService
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.UserManager
import android.text.InputType
import android.util.Log
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodSubtype
import dev.tenshell.kit.Slide
import dev.tenshell.system.Overlay
import dev.tenshell.ui.Look
import java.io.File
import java.nio.channels.FileChannel
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit

/** The hardware keyboard as an input method, which gets key events before the app. */
class Typing : InputMethodService(), Typist.Host {
    private val main = Handler(Looper.getMainLooper())
    /** Finds word predictions on another thread. Keys wait for it only at the end of a word. */
    private val brain = Executors.newSingleThreadExecutor { r -> Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY); r.run() }, "words") }
    private val typist = Typist(this)
    private lateinit var board: Board
    private lateinit var mark: Mark; private lateinit var corner: Overlay

    /** The focused field is in one of our own pages, which move with the panel. */
    private var ours = false
    private var target = 0
    /** The height reported to the app. Other apps keep it until Android has hidden the panel. */
    private var told = 0
    private var shown = false

    override fun onCreate() {
        super.onCreate(); Look.load(this)
        board = Board(this, typist).apply { grown = { move(look(), SystemClock.uptimeMillis() - Slide.MS.toLong()) }; moved = { if (!slide.moving && target == 0) gone() } }
        mark = Mark(applicationContext); corner = Overlay(applicationContext, mark, "TenShell mark", 84, false); mark.visibility = View.GONE
        typist.language = tongue(currentInputMethodSubtype()); brain.execute { engine(typist.language) }
    }
    override fun onDestroy() { super.onDestroy(); main.removeCallbacksAndMessages(null); corner.close(); pane?.close(); brain.shutdown() }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); board.restyle() }

    // ---- Window

    override fun onCreateInputView(): View {
        window.window?.run { setDecorFitsSystemWindows(false); setDimAmount(0f) }
        board.restyle(); (board.parent as? android.view.ViewGroup)?.removeView(board)
        return android.widget.FrameLayout(this).apply { addView(board, android.widget.FrameLayout.LayoutParams(720, Board.TALL)) }
    }
    override fun onEvaluateInputViewShown() = true
    override fun onEvaluateFullscreenMode() = false
    /** Shown only when there is content, even if an app requests it. Our own pages keep it ready and empty. */
    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean {
        if (ours || target > 0) return true
        // Refusing alone leaves it counted as shown, so a later request to show the panel would be ignored.
        main.post { if (target == 0 && !ours) requestHideSelf(0) }
        return false
    }
    override fun onWindowShown() { super.onWindowShown(); shown = true; main.removeCallbacks(cleared); main.post { leaveBack() }; if (target == 0 && !ours) requestHideSelf(0) }
    override fun onWindowHidden() { super.onWindowHidden(); shown = false; if (target == 0) { if (ours) cleared.run() else main.postDelayed(cleared, 400) } }
    /** Android hides the window a little after reporting it hidden. */
    private val cleared = Runnable { if (target == 0) { told = 0; board.slide.set(0f); board.requestLayout() } }

    private val place = IntArray(2)
    override fun onComputeInsets(out: Insets) {
        board.getLocationInWindow(place); val foot = place[1] + board.height
        out.contentTopInsets = foot - told; out.visibleTopInsets = foot - told
        out.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        if (told > 0) out.touchableRegion.set(Rect(0, foot - told, 720, foot)) else out.touchableRegion.setEmpty()
    }

    /** Android would use Back to hide the input method. Back belongs to the app. */
    private fun leaveBack() {
        try { InputMethodService::class.java.getDeclaredMethod("unregisterDefaultOnBackInvokedCallback").apply { isAccessible = true }.invoke(this) } catch (e: ReflectiveOperationException) { Log.w("TenShell", "back: $e") }
    }

    private fun move(tall: Int, start: Long = SystemClock.uptimeMillis() + Slide.AHEAD) {
        if (tall == target) return
        val was = target; target = tall; if (ours || tall > 0) told = tall
        if (ours) {
            if (!shown) requestShowSelf(0)
            currentInputConnection?.performPrivateCommand(Slide.BOARD, Bundle().apply { putInt("tall", tall); putLong("start", start) })
            board.slide.go(tall.toFloat(), start)
        } else if (tall == 0) requestHideSelf(0) // Android hides the window and then brings the app's page after it.
        else if (was == 0 || !shown) { board.slide.set(tall.toFloat()); requestShowSelf(0) }
        else board.slide.go(tall.toFloat(), start)
        board.requestLayout()
    }
    /** Hides the window once the panel is down and no field needs it. */
    private fun gone() { if (shown && typist.kind == Kind.NONE) requestHideSelf(0) }

    override fun changed() {
        // The Chinese list opens and closes without animation, as on a BlackBerry.
        val rest = typist.kind == Kind.WORDS && !starting && target > 0 && board.rests
        val tray = board.tray; val tall = board.look(rest); main.removeCallbacks(lower); resting = rest && board.blank
        if (resting) main.postDelayed(lower, REST)
        if (tray && !board.tray) move(tall, SystemClock.uptimeMillis() - Slide.MS.toLong()) else move(tall); board.invalidate()
        mark.shift = typist.shift; mark.alt = typist.alt; marked()
    }
    /** True while the word row is open but empty. It closes [REST] ms after the last key, so it does not flicker between words. */
    private var resting = false; private var starting = false
    private val lower = Runnable { resting = false; move(board.look()) }
    private fun marked() { val v = if (mark.any) View.VISIBLE else View.GONE; if (mark.visibility != v) mark.visibility = v; mark.invalidate() }

    // ---- Text field

    /** The current cursor selection. [due] holds positions that selection updates are still expected to report. */
    private var at = 0; private var to = 0; private val due = ArrayDeque<Int>()
    private var field: EditorInfo? = null

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        field = info; ours = info.packageName == packageName; due.clear(); at = info.initialSelStart.coerceAtLeast(0); to = info.initialSelEnd.coerceAtLeast(0)
        val kind = kindOf(info); val before = (info.getInitialTextBeforeCursor(120, 0) ?: if (kind == Kind.NONE) "" else currentInputConnection?.getTextBeforeCursor(120, 0))?.toString() ?: ""; val inside = at != to || info.getInitialTextAfterCursor(1, 0)?.firstOrNull()?.isLetter() == true
        if (restarting && kind == typist.kind) { if (typist.composing.isEmpty()) typist.moved(before, inside); return }
        val type = info.inputType; val how = type and InputType.TYPE_MASK_VARIATION; val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        val search = action == EditorInfo.IME_ACTION_SEARCH || how == InputType.TYPE_TEXT_VARIATION_FILTER; val name = how == InputType.TYPE_TEXT_VARIATION_PERSON_NAME || how == InputType.TYPE_TEXT_VARIATION_POSTAL_ADDRESS
        unlist(); starting = !restarting; typist.begin(kind, before, capitals = !search, corrects = !search && !name, learns = kind == Kind.WORDS && info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0, each = type and InputType.TYPE_TEXT_FLAG_CAP_WORDS != 0, inside = inside); starting = false
        if (ours && kind != Kind.NONE && !shown) requestShowSelf(0)
    }
    override fun onFinishInput() {
        super.onFinishInput(); typist.begin(Kind.NONE, "", false, false, false); field = null
        unlist()
        brain.execute { for (e in engines.values) if (e.second.history.fresh) try { e.first.writeText(e.second.history.toString()) } catch (x: java.io.IOException) { Log.w("TenShell", "words: $x") } }
    }
    private fun kindOf(i: EditorInfo): Kind = when (i.inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_PHONE -> Kind.DIAL
        InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_DATETIME -> Kind.FIGURES
        InputType.TYPE_CLASS_TEXT -> when (i.inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD, InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> Kind.LETTERS
            else -> if (i.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) Kind.LETTERS else Kind.WORDS
        }
        else -> Kind.NONE
    }

    override fun onUpdateSelection(oldA: Int, oldB: Int, a: Int, b: Int, from: Int, till: Int) {
        super.onUpdateSelection(oldA, oldB, a, b, from, till)
        if (typist.kind == Kind.NONE || from >= 0 || typist.composing.isNotEmpty()) return
        val n = if (a == b) due.indexOf(a) else -1
        if (n >= 0) { repeat(n + 1) { due.removeFirst() }; return }
        if (a == at && b == to) return
        due.clear(); at = a; to = b
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(120, 0)?.toString() ?: ""; val after = if (a == b) ic.getTextAfterCursor(1, 0)?.firstOrNull() else 'x'
        typist.moved(before, after?.isLetter() == true)
    }

    override fun onAppPrivateCommand(action: String?, data: Bundle?) { if (action == Slide.BOARD && ours && data != null) { typist.begin(Kind.NONE, "", false, false, false); move(0, data.getLong("start")) } }

    // ---- Keys

    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        if (resting) { main.removeCallbacks(lower); main.postDelayed(lower, REST) }
        if (code == KeyEvent.KEYCODE_BACK && list?.up == true) { unlist(); return true }
        if (typist.key(Key(code, true, letter(e, 0), letter(e, KeyEvent.META_ALT_ON), e.repeatCount > 0))) return true
        if (code == KeyEvent.KEYCODE_DEL && typist.kind != Kind.NONE) { at = if (at == to) (at - 1).coerceAtLeast(0) else at; to = at; due += at }
        return false
    }
    override fun onKeyUp(code: Int, e: KeyEvent) = typist.key(Key(code, false, letter(e, 0), letter(e, KeyEvent.META_ALT_ON)))
    private fun letter(e: KeyEvent, meta: Int): Char { val c = e.getUnicodeChar(meta); return if (c and KeyCharacterMap.COMBINING_ACCENT != 0 || c > 0xFFFF) '\u0000' else c.toChar() }

    // ---- Calls from the typing rules

    override fun put(text: String, instead: Int) {
        val ic = currentInputConnection ?: return
        if (instead > 0 && at == to && at >= instead) ic.replaceText(at - instead, at, text, 1, null)
        else { ic.beginBatchEdit(); if (instead > 0) ic.deleteSurroundingText(instead, 0); ic.commitText(text, 1); ic.endBatchEdit() }
        at = minOf(at, to) - (if (at == to) instead else 0) + text.length; at = at.coerceAtLeast(0); to = at; due += at; if (due.size > 40) due.removeFirst()
    }
    override fun compose(text: String) { val ic = currentInputConnection ?: return; if (text.isEmpty()) { ic.setComposingText("", 1); ic.finishComposingText() } else ic.setComposingText(text, 1) }
    override fun press(code: Int) { if (code == KeyEvent.KEYCODE_DEL && at == to && at > 0) { at--; to = at; due += at }; sendDownUpKeyEvents(code) }
    // The field tracks Shift itself, so it is only sent while selecting text.
    private var shifted = false
    override fun choose(code: Int) {
        val ic = currentInputConnection ?: return; val now = SystemClock.uptimeMillis()
        fun send(action: Int, c: Int, meta: Int) = ic.sendKeyEvent(KeyEvent(now, now, action, c, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE, android.view.InputDevice.SOURCE_KEYBOARD))
        val meta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (code == 0) { if (shifted) send(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0); shifted = false; return }
        if (!shifted) { shifted = true; send(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, meta) }
        send(KeyEvent.ACTION_DOWN, code, meta); send(KeyEvent.ACTION_UP, code, meta)
    }
    override fun after(ms: Long, what: Runnable) { main.postDelayed(what, ms) }
    override fun never(what: Runnable) = main.removeCallbacks(what)

    private val engines = HashMap<String, Pair<File, Engine>>(); private val sounds by lazy { Pinyin(open("zh")) }
    private fun open(name: String) = assets.openFd("words/$name.words").use { f -> f.createInputStream().channel.map(FileChannel.MapMode.READ_ONLY, f.startOffset, f.declaredLength) }
    private fun engine(l: String): Engine? {
        if (l == "zh") return null
        engines[l]?.let { return it.second }
        val lex = Lexicon(open(l)); val file = File(filesDir, "typed-$l.txt"); val mine = getSystemService(UserManager::class.java).isUserUnlocked
        val e = Engine(lex, History(if (mine && file.canRead()) file.readText() else "", lex)); if (mine) engines[l] = file to e; return e
    }

    private var job: Future<Engine.Guess?>? = null; private var asked = ""
    override fun guess(word: String, before: String?) {
        job?.cancel(false); asked = word; val l = typist.language
        lateinit var mine: Future<Engine.Guess?>
        mine = brain.submit(Callable { val g = engine(l)?.suggest(word, before); main.post { if (job === mine) settle() }; g }); job = mine
    }
    override fun settle() {
        val j = job ?: return
        // A late result is still shown when it arrives. The end of a word does not wait for it.
        val g = try { j.get(60, TimeUnit.MILLISECONDS) } catch (e: java.util.concurrent.TimeoutException) { Log.w("TenShell", "words: late"); return } catch (e: java.util.concurrent.ExecutionException) { Log.w("TenShell", "words", e); null } catch (e: java.util.concurrent.CancellationException) { null }
        if (job !== j) return; job = null; if (g != null) typist.guessed(asked, g.words, g.correction)
    }
    private inline fun <T> wait(ms: Long, get: () -> T): T? = try { get() } catch (e: java.util.concurrent.TimeoutException) { Log.w("TenShell", "words: over $ms ms"); null } catch (e: java.util.concurrent.CancellationException) { null } catch (e: java.util.concurrent.ExecutionException) { Log.w("TenShell", "words", e); null }
    override fun next(word: String): List<String> { val l = typist.language; val j = brain.submit(Callable { engine(l)?.next(word) ?: emptyList() }); return wait(60) { j.get(60, TimeUnit.MILLISECONDS) } ?: emptyList() }
    override fun picks(letters: String): List<Pinyin.Pick> { val j = brain.submit(Callable { sounds.picks(letters) }); return wait(120) { j.get(120, TimeUnit.MILLISECONDS) } ?: emptyList() }
    override fun learn(before: String?, word: String) { val l = typist.language; brain.execute { engine(l)?.history?.learn(before, word) } }
    override fun forget(word: String) { val l = typist.language; brain.execute { engine(l)?.history?.forget(word) } }

    // ---- Languages

    private fun currentInputMethodSubtype(): InputMethodSubtype? = manager.currentInputMethodSubtype
    private val manager by lazy { getSystemService(android.view.inputmethod.InputMethodManager::class.java) }
    private fun tongue(s: InputMethodSubtype?): String = (s?.languageTag?.ifEmpty { null } ?: resources.configuration.locales[0].language).take(2).takeIf { it in listOf("en", "fr", "de", "es", "zh") } ?: "en"
    override fun onCurrentInputMethodSubtypeChanged(s: InputMethodSubtype) {
        super.onCurrentInputMethodSubtypeChanged(s); val was = typist.language; typist.language = tongue(s); if (was == typist.language) return
        val l = typist.language; brain.execute { if (l == "zh") sounds else engine(l) }
        mark.language = l.uppercase(); marked(); main.removeCallbacks(named); main.postDelayed(named, 1200)
    }
    private val named = Runnable { mark.language = ""; marked() }
    private var choice = -1; private var list: Tongues? = null; private var pane: Overlay? = null
    private fun made() = list ?: Tongues(applicationContext) { n -> val all = offered; unlist(); if (n >= 0 && all != null) all.second.getOrNull(n)?.let { switchInputMethod(all.first.id, it) } }.also { list = it; pane = Overlay(applicationContext, it, "TenShell languages", 720, true) }
    /** Hides the language list, whatever happened to Alt. */
    private fun unlist() { choice = -1; main.removeCallbacks(listed); list?.leave() }
    private val offered get() = manager.inputMethodList.firstOrNull { it.packageName == packageName }?.let { m -> m to manager.getEnabledInputMethodSubtypeList(m, true) }
    private val listed = Runnable { if (choice >= 0) made().show(offered!!.second.map { it.getDisplayName(this, packageName, applicationInfo).toString() }, choice) }
    /**
     * While Alt is held, each Enter moves to the next language and releasing Alt selects it. A short press
     * shows no list.
     */
    override fun language(done: Boolean) {
        val (method, all) = offered ?: return
        if (all.size < 2) return
        if (!done) {
            val again = choice >= 0; val now = if (again) choice else all.indexOfFirst { tongue(it) == typist.language }
            choice = (now + 1) % all.size; main.removeCallbacks(listed); main.postDelayed(listed, if (again) 0 else 200)
        } else if (choice >= 0) { val s = all[choice % all.size]; unlist(); switchInputMethod(method.id, s) }
    }

    private companion object { const val REST = 2500L }
}
