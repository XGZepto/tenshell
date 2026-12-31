package dev.tenshell.system

import android.app.ActivityTaskManager
import android.app.Notification
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.service.notification.StatusBarNotification
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.FrameLayout
import dev.tenshell.home.HomeActivity
import dev.tenshell.hub.AppTalk
import dev.tenshell.hub.Notices
import dev.tenshell.hub.Store
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Field
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Type
import dev.tenshell.ui.Look
import dev.tenshell.ui.early
import kotlin.math.pow

/** BlackBerry 10's Instant Preview, a white banner under the status bar with Reply and Close. */
class Preview(context: Context) : FrameLayout(context) {
    private val window: Overlay
    private var n: StatusBarNotification? = null
    private var name = ""; private var text = ""
    private var icon: Drawable? = null; private var face: Bitmap? = null
    private var canReply = false; private var replying = false; private var hints = listOf<String>()
    private var lit = -1; private var pressed = -1
    private val slide = Glide { invalidate() }; private val glow = Glide { invalidate() }; private val row: Glide = Glide { fades() }; private val swap = Glide { invalidate() }
    private fun fades() { field.alpha = row.at; invalidate() }
    private var glowing = -1
    private val out = Runnable { hide() }
    private val turn = Runnable { if (face != null) swap.go(1f, 300f, ease = Glide::straight) }
    private val field: Field = Field(context, "Reply").apply {
        setTextColor(0xFF262626.toInt()); setHintTextColor(0xFF646464.toInt())
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
        enter = { send(text.toString()); true }
    }

    private val big = Look.text(36f, Look.regular, 0xFF262626.toInt())
    private val small = Look.text(24f, Look.regular, 0xFF626262.toInt())
    private val label = Look.text(30f, Look.regular, 0xFF262626.toInt(), Paint.Align.CENTER)
    private val chip = Look.text(26f, Look.regular, 0xFF262626.toInt())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shade = Paint()

    // The BlackBerry key gives the banner trackpad focus while it is shown.
    private val key = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { if (n != null && ShellService.volume?.visibility != VISIBLE) { awhile(); lit = if (canReply) 1 else 2; window.keys = true; requestFocus(); invalidate() } } }

    init {
        visibility = GONE; setWillNotDraw(false); isFocusable = true; isFocusableInTouchMode = true; defaultFocusHighlightEnabled = false; descendantFocusability = FOCUS_BEFORE_DESCENDANTS
        addView(field, LayoutParams(500, 56).apply { leftMargin = 30; topMargin = BAND + 18 }); field.visibility = GONE
        window = Overlay(context, this, "TenShellPreview", BAND + SHADOW, touch = true); window.top = 40
        context.registerReceiver(key, IntentFilter(Keys.BAND), Context.RECEIVER_NOT_EXPORTED)
    }
    fun close() { context.unregisterReceiver(key); window.close() }

    fun show(s: StatusBarNotification) {
        if (replying || ShellService.reminder?.up == true || ShellService.cover?.up == true || ShellService.sheet?.isShown == true) return
        // Never show message text while the phone is locked, even over a call or the camera.
        if (context.getSystemService(android.app.KeyguardManager::class.java).isDeviceLocked) return
        if (HomeActivity.inFront && HomeActivity.view?.atHub == true) return
        if (try { ActivityTaskManager.getService().focusedRootTaskInfo?.topActivity?.packageName == s.packageName && s.packageName != context.packageName } catch (e: Exception) { false }) return
        val x = s.notification.extras; val id = Notices.talkOf(s)
        val last = x.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Parcelable::class.java)?.let { Notification.MessagingStyle.Message.getMessagesFromBundleArray(it).lastOrNull() }
        name = (x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: last?.senderPerson?.name ?: x.getCharSequence(Notification.EXTRA_TITLE) ?: AppTalk.label(context, s.packageName)).toString()
        text = (last?.text ?: x.getCharSequence(Notification.EXTRA_TEXT) ?: "").toString().replace('\n', ' ')
        if (x.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)) last?.senderPerson?.name?.let { text = "$it: $text" }
        n = s; canReply = Notices.answer(s.notification) != null
        icon = try { s.notification.smallIcon?.loadDrawable(context)?.mutate()?.apply { setTint(s.notification.color.takeIf { it != 0 } ?: 0xFF0092CC.toInt()) } } catch (e: Exception) { null }
        face = id?.let { Store.of(context).talk(it)?.face } ?: (s.notification.getLargeIcon()?.loadDrawable(context) as? android.graphics.drawable.BitmapDrawable)?.bitmap
        lit = -1; pressed = -1; swap.set(0f); row.set(0f); field.visibility = GONE
        visibility = VISIBLE; band(true); size()
        slide.set(-720f); slide.go(0f, 300f, ease = { t -> if (t >= 1f) 1f else 1 - 2f.pow(-10 * t) })
        removeCallbacks(out); postDelayed(out, 5000); removeCallbacks(turn); postDelayed(turn, 2000)
    }
    /** Hides the banner for something more urgent, unless a reply is being typed. */
    fun aside() { if (!replying && n != null) hide() }
    /** Hides the banner when its notification is removed or read. */
    fun gone(key: String) { if (n?.key == key && !replying) hide() }

    private fun stay() = removeCallbacks(out)
    private fun awhile() { stay(); if (!replying) postDelayed(out, 5000) }
    private fun hide() { stay(); removeCallbacks(turn); replying = false; n = null; visibility = GONE; window.keys = false; band(false); field.fill("") }
    private fun band(up: Boolean) = Band.up(context, this, up)
    private fun size() { window.tall = BAND + SHADOW + if (replying) ROW + (if (hints.isEmpty()) 0 else CHIPS) else 0 }

    private fun open() {
        val s = n ?: return; val id = Notices.talkOf(s); hide()
        if (id != null && s.notification.category == android.app.Notification.CATEGORY_EMAIL) { dev.tenshell.hub.NoticePage.open(context, s); return Desk.work.execute { dev.tenshell.hub.Store.of(context).fresh(id, 0) } }
        if (id != null) HomeActivity.view?.hubNext = true
        if (id != null) context.startActivity(homeIntent(context).putExtra("talk", id), Go.plain()) else dev.tenshell.hub.NoticePage.open(context, s)
    }
    private fun reply() {
        val s = n ?: return
        stay(); replying = true; hints = Notices.hints(s); size(); window.keys = true
        field.visibility = VISIBLE; field.alpha = 0f; row.go(1f, 150f, ease = Glide::straight) { field.requestFocus() }
    }
    private fun send(words: String) {
        val s = n ?: return; if (words.isBlank()) return
        hide()
        Desk.work.execute {
            val kept = Notices.talkOf(s)?.let { Store.of(context).talk(it) }
            if (kept != null) { val t = AppTalk(context, kept); t.send(words); t.read() } else Notices.say(context, s, words)
        }
    }

    // ---- Drawing

    override fun onDraw(c: Canvas) {
        val low = height - SHADOW.toFloat()
        shade.shader = LinearGradient(0f, low, 0f, low + SHADOW, 0x59000000, 0, Shader.TileMode.CLAMP); c.drawRect(0f, low, 720f, height.toFloat(), shade)
        p.color = Color.WHITE; c.drawRect(0f, 0f, 720f, low, p)
        c.save(); c.translate(slide.at, 0f)
        val a = swap.at
        if (a < 1f) icon?.let { it.setBounds(20, 21, 76, 77); it.alpha = ((1 - a) * 255).toInt(); it.draw(c) }
        if (a > 0f) face?.let { f -> val l = c.saveLayerAlpha(16f, 17f, 80f, 81f, (a * 255).toInt()); Type.face(c, f, 16f, 17f, 64f); c.restoreToCount(l) }
        val end = if (replying) 632f else if (canReply) 562f else 632f
        Look.short(name, big, end - 96f).let { c.drawText(it, 0, it.length, 96f, 45f, big) }
        Look.short(text, small, end - 96f).let { c.drawText(it, 0, it.length, 96f, 78f, small) }
        c.restore()
        if (canReply && !replying) cell(c, 1, 575f, "arrow-bend-up-left")
        cell(c, 2, 645f, "x")
        if (lit == 0) { p.style = Paint.Style.STROKE; p.strokeWidth = 4f; p.color = Look.ACCENT; c.drawRect(2f, 2f, end, BAND - 2f, p); p.style = Paint.Style.FILL }
        if (!replying) return
        val k = row.at; val y = BAND.toFloat()
        p.color = Look.fade(0xFFF0F0F0.toInt(), k); c.drawRect(18f, y + 10f, 548f, y + 82f, p)
        p.color = Look.fade(if (lit == 3 || pressed == 3) Look.FOCUS else 0xFFF0F0F0.toInt(), k); c.drawRect(562f, y + 10f, 702f, y + 82f, p)
        label.color = Look.fade(if (lit == 3 || pressed == 3) Color.WHITE else 0xFF262626.toInt(), k); c.drawText("Send", 632f, y + 56f, label)
        var x = 18f
        for ((i, h) in hints.withIndex()) {
            val t = Look.short(h, chip, 260f); val w = chip.measureText(t, 0, t.length) + 40f; if (x + w > 706f) break
            val on = lit == 10 + i || pressed == 10 + i
            p.color = Look.fade(if (on) Look.FOCUS else 0xFFE6E6E6.toInt(), k); c.drawRect(x, y + ROW, x + w, y + ROW + 54f, p)
            chip.color = Look.fade(if (on) Color.WHITE else 0xFF262626.toInt(), k); c.drawText(t, 0, t.length, x + 20f, y + ROW + 36f, chip); x += w + 10f
        }
    }
    private fun cell(c: Canvas, what: Int, x: Float, icon: String) {
        val g = if (lit == what) 1f else if (glowing == what) glow.at else 0f
        if (g > 0f) { p.color = Look.fade(0xFF0092CC.toInt(), g); c.drawRect(x, 0f, x + 70f, 8f, p) }
        Look.icon(c, icon, x + 35f, 54f, 44f, 0xFF262626.toInt())
    }

    // ---- Touch and keys

    private fun at(x: Float, y: Float): Int {
        if (y < BAND) return if (x > 640f) 2 else if (canReply && !replying && x > 570f) 1 else 0
        if (!replying) return -1
        if (y < BAND + ROW) return if (x > 555f) 3 else 4
        var l = 18f
        for ((i, h) in hints.withIndex()) { val w = chip.measureText(h).coerceAtMost(260f) + 40f; if (x in l..l + w) return 10 + i; l += w + 10f }
        return -1
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { stay(); lit = -1; pressed = at(e.x, e.y); glowing = pressed; glow.go(1f, 200f); invalidate() }
            MotionEvent.ACTION_UP -> { val w = pressed; pressed = -1; glow.go(0f, 200f); invalidate(); if (w >= 0 && at(e.x, e.y) == w) press(w) else if (!replying) postDelayed(out, 5000) }
            MotionEvent.ACTION_CANCEL -> { pressed = -1; glow.go(0f, 200f); invalidate() }
        }
        return true
    }
    private fun press(w: Int) { when (w) { 0 -> open(); 1 -> reply(); 2 -> hide(); 3 -> send(field.text.toString()); 4 -> field.requestFocus(); else -> hints.getOrNull(w - 10)?.let(::send) } }

    /** Moves focus from the text field to the suggested replies or Send, before the cursor takes the key. */
    override fun dispatchKeyEventPreIme(e: KeyEvent): Boolean {
        if (replying && field.isFocused && (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN || e.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && field.selectionEnd == field.length() && field.length() > 0)) {
            if (e.action == KeyEvent.ACTION_DOWN) { lit = if (e.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && hints.isNotEmpty()) 10 else 3; requestFocus(); invalidate() }
            return true
        }
        return super.dispatchKeyEventPreIme(e)
    }
    override fun onKeyPreIme(code: Int, e: KeyEvent) = early(code, e, ::onKeyDown)
    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_BACK) { if (e.action == KeyEvent.ACTION_UP) hide(); return true }
        return super.dispatchKeyEvent(e)
    }
    override fun onKeyDown(code: Int, e: KeyEvent): Boolean {
        val order = if (replying) listOf(3) + hints.indices.map { 10 + it } else listOfNotNull(0, if (canReply) 1 else null, 2)
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> lit = order.getOrNull(order.indexOf(lit) - 1) ?: lit
            KeyEvent.KEYCODE_DPAD_RIGHT -> lit = order.getOrNull(order.indexOf(lit) + 1) ?: lit
            KeyEvent.KEYCODE_DPAD_DOWN -> if (replying) { if (lit == 3 && hints.isNotEmpty()) lit = 10 } else hide()
            KeyEvent.KEYCODE_DPAD_UP -> if (replying) { lit = -1; field.requestFocus() }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0 && lit >= 0) { val w = lit; lit = -1; press(w) }
            KeyEvent.KEYCODE_R -> if (!replying && canReply) { lit = -1; reply() }
            KeyEvent.KEYCODE_DEL, KeyEvent.KEYCODE_ENDCALL -> hide()
            else -> return super.onKeyDown(code, e)
        }
        if (n != null) awhile()
        invalidate(); return true
    }

    private companion object { const val BAND = 98; const val SHADOW = 11; const val ROW = 92; const val CHIPS = 66 }
}
