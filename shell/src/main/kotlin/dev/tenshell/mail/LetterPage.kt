package dev.tenshell.mail

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.SystemClock
import android.text.StaticLayout
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.Choreographer
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.VelocityTracker
import android.widget.FrameLayout
import dev.tenshell.hub.Attached
import dev.tenshell.hub.Bit
import dev.tenshell.hub.Notices
import dev.tenshell.hub.People
import dev.tenshell.hub.Store
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Glide
import dev.tenshell.kit.Held
import dev.tenshell.kit.Page
import dev.tenshell.kit.Type
import dev.tenshell.people.Cards
import dev.tenshell.system.Go
import dev.tenshell.texts.Files
import dev.tenshell.ui.Look
import dev.tenshell.ui.Scroll
import java.io.File
import java.util.Date
import kotlin.math.abs
import kotlin.math.max

/**
 * One letter, as BB10 shows it: who wrote it stands at the top; under that, moving as one, whom it went to,
 * its files, its subject and what it says. [near]: the letters of the list it was opened from.
 */
class LetterPage(context: Context, private var l: Letter, private val near: () -> List<Letter> = { emptyList() }) : Page(context) {
    private var body: Body? = null
    private var why: String? = null
    private var box: Box? = null; private var shelf = ""
    private var face: Bitmap? = null; private var known: Long? = null
    private val web = LetterView.take(context)
    private var shown = false
    private val scroll = Scroll()

    // ---- what stands over the text

    /** A place in it for a finger and the trackpad. */
    private inner class Spot(val key: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val held: (() -> Held)? = null, val run: () -> Unit)
    private inner class Part(val tall: Float, val spots: List<Spot> = emptyList(), val draw: (Canvas, Float) -> Unit)
    private var parts = listOf<Part>()
    private val head get() = parts.sumOf { it.tall.toDouble() }.toFloat()
    private var spots = listOf<Spot>()

    private var open = false           // whom it went to
    private var unfolded = false       // several files
    private val steps = HashMap<Long, Float>()
    private var rest = false           // files beyond the fourth

    private val name = Look.text(31.7f, Look.semibold, 0); private val date = Look.text(27.7f, Look.light, 0, Paint.Align.RIGHT)
    private val small = Look.text(27.7f, Look.regular, 0); private val tiny = Look.text(23.7f, Look.regular, 0); private val medium = Look.text(31.7f, Look.regular, 0)
    private val chip = Look.text(31.7f, Look.regular, 0, Paint.Align.CENTER); private val label = Look.text(24f, Look.lightItalic, 0)
    private val titled = Look.text(43.5f, Look.semibold, 0); private val middle = Look.text(28f, Look.regular, 0, Paint.Align.CENTER)
    private fun ink(key: String) = if (lights(key)) Color.WHITE else colors.text
    private fun soft(key: String) = if (lights(key)) 0xD0FFFFFF.toInt() else colors.second
    private fun line(c: Canvas, y: Float) { fill.color = colors.rule; c.drawRect(0f, y - 2f, W, y, fill) }
    private fun ground(c: Canvas, s: Spot, y: Float) { if (lights(s.key)) { fill.color = Look.FOCUS; c.drawRect(s.x0, y + s.y0, s.x1, y + s.y1, fill) } else if (presses(s.key)) { fill.color = if (colors.bright) 0x1A000000 else 0x26FFFFFF; c.drawRect(s.x0, y + s.y0, s.x1, y + s.y1, fill) } }

    private fun lay() {
        val out = ArrayList<Part>()
        if (open) {
            out += Part(90f) { c, y -> small.color = colors.second; c.drawText(Look.short("Account: ${box?.label.orEmpty()}", small, 680f).toString(), 24f, y + 38f, small); c.drawText(Look.short("Folder: $shelf", small, 680f).toString(), 24f, y + 74f, small) }
            for ((n, w) in listOf("To" to l.to, "Cc" to l.cc, "Bcc" to l.bcc)) if (w.isNotEmpty()) out += whom(n, w)
        }
        if (l.answered > 0 || l.forwarded > 0) out += Part(46f) { c, y ->
            val on = l.forwarded > l.answered; val at = max(l.answered, l.forwarded)
            Look.icon(c, if (on) "arrow-bend-up-right" else "arrow-bend-up-left", 36f, y + 23f, 28f, colors.second); tiny.color = colors.second
            c.drawText((if (on) "You forwarded this message" else "You replied to this message") + if (at > 1) " on ${DateFormat.getMediumDateFormat(context).format(Date(at))} at ${DateFormat.getTimeFormat(context).format(Date(at))}" else "", 62f, y + 31f, tiny)
        }
        if (l.out && l.trouble.isNotEmpty()) out += Part(88f, listOf(Spot("again", 0f, 0f, W, 86f) { again() })) { c, y -> small.color = if (lights("again")) Color.WHITE else RED; c.drawText("Not sent", 24f, y + 54f, small); Look.icon(c, "arrow-counter-clockwise", 667f, y + 43f, 44f, ink("again")); line(c, y + 88f) }
        val files = body?.pieces?.filter { it.piece.cid == null }.orEmpty()
        if (files.size > 1) {
            val s = listOf(Spot("files", 0f, 0f, 603f, 86f) { unfolded = !unfolded; again_() }, Spot("all", 604f, 0f, W, 86f) { files.forEach(::fetch) })
            out += Part(88f, s) { c, y ->
                small.color = ink("files"); c.drawText("${files.size} Attachments", 24f, y + 53f, small); fill.color = ink("files"); fill.strokeWidth = 3f; val up = if (unfolded) -1 else 1; c.drawLine(552f, y + 43f - 5f * up, 563f, y + 43f + 6f * up, fill); c.drawLine(563f, y + 43f + 6f * up, 574f, y + 43f - 5f * up, fill)
                fill.color = colors.bandRule; c.drawRect(603f, y + 8f, 604f, y + 78f, fill); Look.icon(c, if (files.all { it.file != null }) "check" else "download-simple", 662f, y + 43f, 44f, if (lights("all")) Color.WHITE else if (files.all { it.file != null }) Look.ACCENT else colors.text); line(c, y + 88f)
            }
        }
        if (files.size == 1 || unfolded) for ((n, k) in files.withIndex()) {
            if (n == 4 && !rest && files.size > 5) { out += Part(88f, listOf(Spot("rest", 0f, 0f, W, 86f) { rest = true; again_() })) { c, y -> small.color = ink("rest"); c.drawText("${files.size - 4} More", 24f, y + 53f, small); line(c, y + 88f) }; break }
            out += file(k)
        }
        val high = if (l.rank != 0) 40f else 0f; val wide = W - 48f - high - if (l.flag) 48f else 0f
        val t = StaticLayout.Builder.obtain(l.titled, 0, l.titled.length, titled, wide.toInt()).setLineSpacing(0f, 1.02f).build(); val tall = max(88f, t.height + 36f)
        out += Part(tall, listOf(Spot("subject", 0f, 0f, W, tall - 2f, { Held(l.titled, "", listOf(Act("Copy", "copy", "C") { copy(l.titled) })) }) {})) { c, y ->
            if (l.rank != 0) Look.icon(c, if (l.rank > 0) "exclamation-mark-bold" else "arrow-down", 40f, y + tall / 2, 40f, if (lights("subject")) Color.WHITE else if (l.rank > 0) RED else colors.second)
            if (l.flag) Look.icon(c, "flag-fill", 684f, y + tall / 2, 40f, if (lights("subject")) Color.WHITE else RED)
            titled.color = ink("subject"); c.save(); c.translate(24f + high, y + (tall - t.height) / 2 - 1f); t.draw(c); c.restore(); if (dear) { fill.color = RED; c.drawRect(W - 8f, y, W, y + tall - 2f, fill) }; line(c, y + tall)
        }
        if (blocked) out += Part(88f, listOf(Spot("outside", 0f, 0f, W, 86f) { outside() })) { c, y -> tiny.color = soft("outside"); tiny.typeface = Look.semibold; c.drawText("Load external images", 24f, y + 51f, tiny); tiny.typeface = Look.regular; Look.icon(c, "download-simple", 667f, y + 43f, 44f, ink("outside")); line(c, y + 88f) }
        parts = out; var y = 0f; spots = buildList { for (p in out) { for (s in p.spots) add(Spot(s.key, s.x0, y + s.y0, s.x1, y + s.y1, s.held, s.run)); y += p.tall } }
        place()
    }
    private fun whom(name: String, w: List<Whose>): Part {
        val tall = 44f + 60f * ((w.size + 2) / 3) + 6f
        return Part(tall, w.mapIndexed { n, p -> val x = 16f + 234f * (n % 3); val y = 38f + 60f * (n / 3); Spot("$name$n", x, y, x + 218f, y + 48f, { Held(p.called, p.at, person(p)) }) { person(p).first().run() } }) { c, y ->
            label.color = colors.second; c.drawText(name, 16f, y + 28f, label)
            for ((n, p) in w.withIndex()) {
                val x = 16f + 234f * (n % 3); val top = y + 38f + 60f * (n / 3); val k = "$name$n"
                fill.color = if (lights(k)) Look.FOCUS else if (colors.bright) 0xFFE6E6E6.toInt() else 0xFF2D2D2D.toInt(); c.drawRoundRect(x, top, x + 218f, top + 48f, 4f, 4f, fill)
                if (presses(k)) { fill.color = 0x26808080; c.drawRoundRect(x, top, x + 218f, top + 48f, 4f, 4f, fill) }
                chip.color = ink(k); val s = Look.short(names[p.at] ?: p.called, chip, 198f); c.drawText(s, 0, s.length, x + 109f, top + 36f, chip)
            }
            line(c, y + tall)
        }
    }
    private val names = HashMap<String, String>()
    private fun file(k: Kept): Part {
        val b = Bit(Uri.EMPTY, k.piece.type, k.piece.name); val key = "file${k.id}"
        return Part(88f, listOf(Spot(key, 0f, 0f, W, 86f, { Held(k.piece.name, size(k), listOf(Act("Open", "arrow-square-out", "O") { open(k) }, Act("Save", "save", "V") { fetch(k) { Attached.save(pages, bit(it, k)) } }, Act("Share", "share-network") { fetch(k) { share(it, k) } })) }) { open(k) })) { c, y ->
            Look.icon(c, b.icon, 52f, y + 43f, 56f, ink(key)); medium.color = ink(key); val step = steps[k.id]
            val s = TextUtils.ellipsize(k.piece.name, medium, 540f, TextUtils.TruncateAt.MIDDLE); c.drawText(s, 0, s.length, 96f, y + 42f, medium)
            if (step != null) { fill.color = colors.bandRule; c.drawRect(96f, y + 58f, 640f, y + 64f, fill); fill.color = if (lights(key)) Color.WHITE else Look.ACCENT; c.drawRect(96f, y + 58f, 96f + 544f * step, y + 64f, fill) }
            else { tiny.color = soft(key); c.drawText(size(k), 96f, y + 72f, tiny) }
            if (k.file != null) Look.icon(c, "check", 676f, y + 43f, 40f, if (lights(key)) Color.WHITE else Look.ACCENT); line(c, y + 88f)
        }
    }
    private fun size(k: Kept) = android.text.format.Formatter.formatShortFileSize(context, k.file?.length() ?: k.piece.size)

    // ---- come and gone

    /** The text, cut where the page's own bars stand. */
    private val sheet = object : FrameLayout(context) {
        override fun onSizeChanged(w: Int, h: Int, a: Int, b: Int) { clipBounds = android.graphics.Rect(0, 0, w, h) }
        override fun onInterceptTouchEvent(e: MotionEvent) = watch(e)
        override fun onTouchEvent(e: MotionEvent) = finger(e)
        override fun requestDisallowInterceptTouchEvent(no: Boolean) { if (!no) super.requestDisallowInterceptTouchEvent(no) }
        override fun dispatchDraw(c: Canvas) {
            super.dispatchDraw(c)
            val k = links.getOrNull(link) ?: return; if (on != On.BODY || !shown) return
            fill.color = 0x500092CC; val y = head - scroll.at; c.drawRoundRect(k.x0 - web.scrollX - 4f, y + k.y0 - 2f, k.x1 - web.scrollX + 4f, y + k.y1 + 2f, 3f, 3f, fill)
        }
    }
    init {
        put(sheet, 0, HEAD.toInt(), W.toInt(), (H - HEAD).toInt()); sheet.addView(web, FrameLayout.LayoutParams(W.toInt(), FrameLayout.LayoutParams.WRAP_CONTENT)); web.alpha = 0f
        web.link = ::go; web.grown = { place(); if (shown) web.links { links = it } }
        web.ready = { shown = true; web.alpha = 1f; place(); web.links { links = it }; invalidate() }
        bar(); lay()
    }
    private var came = false; private var closed = false
    private val dear get() = priority; private var priority = false
    override fun came() { if (came) { reload(); return }; came = true; load() }
    override fun seen() { reload() }
    override fun left() { removeCallbacks(hold) }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); if (!closed && !pages.has(this)) { closed = true; LetterView.give(web) } }

    private fun load() {
        Desk.work.execute {
            val s = Letters.of(context); val b = s.box(l.box); val f = s.folders(l.box).firstOrNull { it.id == l.folder }?.name.orEmpty(); val one = People.of(context, l.who.at); val d = Store.of(context).dear()[l.who.at] ?: (one?.dear == true)
            for (w in l.to + l.cc + l.bcc) if (w.name.isEmpty()) People.of(context, w.at)?.let { names[w.at] = it.name }
            post { box = b; shelf = f; face = one?.face; known = one?.id; priority = d; bar(); lay(); invalidate() }
        }
        why = null; Post.read(l) { b, no -> if (closed) return@read; body = b; why = no; if (b != null) show(b); lay(); invalidate() }
        if (!l.seen) Desk.work.execute { Post.seen(listOf(l), true) }
    }
    /** Its marks may have changed meanwhile. */
    private fun reload() = Desk.work.execute { val n = Letters.of(context).letter(l.id); post { if (n != null) { l = n; bar(); lay(); invalidate() } } }
    private var wants = false
    private val blocked get() = !wants && body?.html?.let(Mime::reaches) == true
    private fun show(b: Body) {
        val at = b.pieces.filter { it.piece.cid != null }.associate { k -> k.piece.cid!! to { k.file ?: wait(k) } }
        web.load(b.html, b.text, at, wants, colors.bright)
    }
    /** A picture in the text is brought while the text already stands. Called away from the main thread. */
    private fun wait(k: Kept): File? { val done = java.util.concurrent.CountDownLatch(1); var f: File? = null; Post.fetch(l, k, {}) { f = it; done.countDown() }; done.await(40, java.util.concurrent.TimeUnit.SECONDS); return f }
    private fun outside() { wants = true; if (on == On.TOP) spots.firstOrNull { it.key == "subject" }?.let { lit = it.key }; body?.let(::show); lay(); invalidate() }

    private fun again_() { lay(); invalidate() }
    private fun place() { web.translationY = head - scroll.at; val b = if (shown) web.height.toFloat() else if (body == null) 260f else 0f; scroll.end = max(0f, head + b + 96f - (H - HEAD)); if (scroll.at > scroll.end && !drags) scroll.to(scroll.end); invalidate(); sheet.invalidate() }

    private fun bar() = foot.set {
        start = Foot.Start.BACK; onStart = { pages.back() }; dots = true; onDots = { pages.menu() }
        val mine = box?.address.orEmpty()
        if (l.out || l.role == Role.DRAFTS) { left = null; middle = Act("Edit", "pencil-simple") { edit() }; right = null }
        else { left = Act("Reply", "arrow-bend-up-left") { answer(1) }; middle = if (many(mine)) Act("Reply All", "arrow-bend-double-up-left") { answer(2) } else null; right = Act("Forward", "arrow-bend-up-right") { answer(3) } }
    }
    private fun many(mine: String) = Answer.all(l, mine).let { it.first.size + it.second.size > 1 }

    // ---- drawn

    override fun onDraw(c: Canvas) {
        fill.color = colors.surface; c.drawRect(0f, 0f, W, H, fill)
        if (scroll.step(Choreographer.getInstance().frameTimeNanos)) postInvalidateOnAnimation()
        web.translationY = head - scroll.at; sheet.invalidate()
        c.save(); c.clipRect(0f, HEAD, W, H); var y = HEAD - scroll.at
        for (p in parts) { if (y < H && y + p.tall > HEAD) { val at = y - (HEAD - scroll.at); for (s in spots) if (s.y0 >= at && s.y0 < at + p.tall && p.spots.any { it.key == s.key } && !s.key[0].isUpperCase()) ground(c, s, HEAD - scroll.at); p.draw(c, y) }; y += p.tall }
        if (body == null) {
            middle.color = colors.second
            if (why != null) { c.drawText(why!!, W / 2, y + 110f, middle) }
            else if (SystemClock.uptimeMillis() - born > 250) { busy(c, W / 2, y + 120f); postInvalidateOnAnimation() } else postInvalidateDelayed(120)
        }
        c.restore()
        // Who wrote it, over all that moves.
        fill.color = if (on == On.HEAD) Look.FOCUS else colors.surface; c.drawRect(0f, 0f, W, BAR, fill.apply { if (on == On.HEAD) color = colors.surface }); fill.color = if (on == On.HEAD) Look.FOCUS else colors.surface; c.drawRect(0f, BAR, W, HEAD - 2f, fill)
        if (presses("head")) { fill.color = if (colors.bright) 0x1A000000 else 0x26FFFFFF; c.drawRect(0f, BAR, W, HEAD - 2f, fill) }
        fill.color = if (colors.bright) 0xFFE1E1E1.toInt() else colors.rule; c.drawRect(0f, HEAD - 2f, W, HEAD, fill)
        if (face != null) Type.face(c, face!!, 16f, 70f, 60f) else Type.figure(c, 16f, 70f, 60f, colors.bright)
        val white = on == On.HEAD; val whole = "${DateFormat.getMediumDateFormat(context).format(Date(l.time))} ${DateFormat.format(DateFormat.getBestDateTimePattern(resources.configuration.locales[0], if (DateFormat.is24HourFormat(context)) "Hms" else "hms"), Date(l.time))}"
        date.color = if (white) 0xD0FFFFFF.toInt() else colors.second; val who = l.who.called.let { if (l.out || l.role == Role.DRAFTS || l.role == Role.SENT) "To: " + (l.to.firstOrNull()?.called ?: "") + if (l.to.size + l.cc.size > 1) " + ${l.to.size + l.cc.size - 1}" else "" else it }
        name.color = if (white) Color.WHITE else colors.text
        // A long name stands over the date, a short one beside it.
        val d = if (open && !l.out) l.who.at else whole; val room = 612f - date.measureText(d) - 16f
        if (name.measureText(who) <= room) { c.drawText(who, 90f, 137f, name); c.drawText(d, 700f, 137f, date) }
        else { val s = Look.short(who, name, 610f); c.drawText(s, 0, s.length, 90f, 97f, name); val t = Look.short(d, date, 610f); c.drawText(t, 0, t.length, 700f, 137f, date) }
    }
    private val born = SystemClock.uptimeMillis()
    private fun busy(c: Canvas, x: Float, y: Float) { val t = SystemClock.uptimeMillis() % 1000 / 1000f; fill.style = Paint.Style.STROKE; fill.strokeWidth = 7f; fill.color = colors.bandRule; c.drawCircle(x, y, 40f, fill); fill.color = Look.ACCENT; c.drawArc(x - 40f, y - 40f, x + 40f, y + 40f, t * 360f, 90f, false, fill); fill.style = Paint.Style.FILL }

    /** The bar at the foot goes while one reads on, and comes back on the way up. */
    private val hide: Glide = Glide { foot.translationY = 96f * hide.at - lift }
    private fun bars(there: Boolean) { val to = if (there) 0f else 1f; if (hide.to != to) hide.go(to, 200f) }

    // ---- the finger

    private val speed = VelocityTracker.obtain()
    private var x0 = 0f; private var y0 = 0f; private var last = 0f; private var drags = false; private var not = false; private var menus = false
    private var hit: Spot? = null; private var pressed: String? = null; private var pressedAt = 0L
    private fun presses(k: String) = pressed == k && (SystemClock.uptimeMillis() - pressedAt >= 100 || run { postInvalidateDelayed(100); false })
    private fun track(e: MotionEvent) { if (e.actionMasked == MotionEvent.ACTION_DOWN) speed.clear(); val raw = MotionEvent.obtain(e).apply { offsetLocation(e.rawX - e.x, e.rawY - e.y) }; speed.addMovement(raw); raw.recycle() }
    private val hold = Runnable { val h = hit?.held?.invoke() ?: return@Runnable; menus = true; hit = null; pressed = null; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); pages.menu.hold(h, acts()); invalidate() }

    private fun watch(e: MotionEvent): Boolean {
        track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; last = y0; drags = scroll.moving; not = false; scroll.grab(); if (on != On.NONE) { on = On.NONE; foot.light(-1); invalidate() }; if (drags || e.y < head - scroll.at) return true }
            MotionEvent.ACTION_POINTER_DOWN -> not = true
            MotionEvent.ACTION_MOVE -> { val dy = e.rawY - y0; if (!not && abs(e.rawX - x0) > 12 && abs(e.rawX - x0) > abs(dy)) not = true; if (!not && abs(dy) > 12) { drags = true; last = e.rawY; return true } }
        }
        return false
    }
    private fun finger(e: MotionEvent): Boolean {
        if (e.actionMasked != MotionEvent.ACTION_DOWN) track(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> if (!drags) {
                val y = e.y + scroll.at; hit = spots.firstOrNull { e.x >= it.x0 && e.x < it.x1 && y >= it.y0 && y < it.y1 }; pressed = hit?.key; pressedAt = SystemClock.uptimeMillis(); if (hit?.held != null) postDelayed(hold, 500); invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (menus) { pages.menu.finger(e.rawX, e.rawY); return true }
                val dy = e.rawY - last
                if (drags) { scroll.drag(dy); last = e.rawY; if (dy < -2f && scroll.at > 8f) bars(false) else if (dy > 2f) bars(true) } else if (abs(e.rawY - y0) > 12) { drags = true; last = e.rawY; hit = null; pressed = null } else if (abs(e.rawX - x0) > 24) { hit = null; pressed = null }
                if (hit == null) removeCallbacks(hold); invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold); if (menus) { menus = false; pages.menu.let(); return true }
                speed.computeCurrentVelocity(1000); val h = hit; hit = null; pressed = null
                if (drags) { drags = false; scroll.release(-speed.yVelocity, System.nanoTime()); if (scroll.at >= scroll.end - 8f) bars(true) } else if (e.actionMasked == MotionEvent.ACTION_UP) if (why != null && e.y > head - scroll.at) load() else h?.run?.invoke()
                invalidate()
            }
        }
        return true
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val there = e.y in BAR..HEAD
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { pressed = if (there) "head" else null; pressedAt = SystemClock.uptimeMillis(); on = On.NONE }
            MotionEvent.ACTION_MOVE -> if (!there) pressed = null
            MotionEvent.ACTION_UP -> { if (pressed == "head") details(); pressed = null }
            MotionEvent.ACTION_CANCEL -> pressed = null
        }
        invalidate(); return true
    }
    private fun details() { open = !open; lay(); if (open) scroll.to(0f); invalidate() }
    override fun lets(x: Float, y: Float) = !web.canScrollHorizontally(-1) || y < HEAD + head - scroll.at

    // ---- trackpad and keys

    private enum class On { NONE, HEAD, TOP, BODY, FOOT }
    private var on = On.NONE; private var lit = ""
    private var links = listOf<LetterView.Link>(); private var link = -1
    private fun lights(k: String) = on == On.TOP && lit == k
    private val low get() = H - HEAD - 96f
    private fun stand(s: Spot) { on = On.TOP; lit = s.key; if (s.y0 < scroll.at) scroll.glide(max(0f, s.y0 - 8f)) else if (s.y1 > scroll.at + low) scroll.glide(minOf(scroll.end, s.y1 - low + 8f)); invalidate() }
    private fun down() {
        when (on) {
            On.NONE, On.HEAD -> if (on == On.NONE && scroll.at > head) body(1) else spots.firstOrNull()?.let(::stand) ?: body(1)
            On.TOP -> { val s = spots.firstOrNull { it.key == lit }; val n = spots.filter { it.y0 > (s?.y0 ?: 0f) + 20f }; val row = n.minOfOrNull { it.y0 }; n.filter { it.y0 == row }.minByOrNull { abs(it.x0 - (s?.x0 ?: 0f)) }?.let(::stand) ?: run { link = -1; on = On.BODY; body(1) } }
            On.BODY -> body(1); On.FOOT -> {}
        }
    }
    private fun up() {
        when (on) {
            On.FOOT -> { foot.light(-1); on = On.BODY; body(-1) }
            On.NONE -> body(-1); On.BODY -> body(-1)
            On.TOP -> { val s = spots.firstOrNull { it.key == lit }; val n = spots.filter { it.y0 < (s?.y0 ?: 0f) - 20f }; val row = n.maxOfOrNull { it.y0 }; n.filter { it.y0 == row }.minByOrNull { abs(it.x0 - (s?.x0 ?: 0f)) }?.let(::stand) ?: run { on = On.HEAD; scroll.glide(0f) } }
            On.HEAD -> {}
        }
    }
    /** Through the text: to the next link that can be seen, else a few lines on. */
    private fun body(way: Int) {
        val was = links.getOrNull(link); on = On.BODY; val a = scroll.at - head; val b = a + low
        val next = if (way > 0) links.indices.firstOrNull { links[it].y0 > (was?.takeIf { w -> w.y1 > a }?.y0 ?: (a - 1f)) + 4f && links[it].y1 <= b } else links.indices.lastOrNull { links[it].y0 < (was?.takeIf { w -> w.y0 < b }?.y0 ?: (b + 1f)) - 4f && links[it].y0 >= max(0f, a) }
        if (next != null) link = next
        else if (way > 0) { if (scroll.at >= scroll.end - 1f) { bars(true); if (foot.enter()) on = On.FOOT } else { scroll.glide(minOf(scroll.end, scroll.at + 150f)); if (scroll.to_() > 8f) bars(false) } }
        else { if (scroll.at <= max(0f, head - low) + 1f && (link < 0 || was == null || was.y0 < 200f) && scroll.at < 60f + head) { link = -1; spots.lastOrNull()?.let(::stand) } else scroll.glide(max(0f, scroll.at - 150f)); bars(true) }
        invalidate()
    }
    private fun Scroll.to_() = at + 150f

    override fun key(code: Int, e: KeyEvent): Boolean {
        when (code) {
            KeyEvent.KEYCODE_DPAD_DOWN -> down(); KeyEvent.KEYCODE_DPAD_UP -> up()
            KeyEvent.KEYCODE_DPAD_LEFT -> if (on == On.FOOT) foot.step(-1) else if (on == On.TOP) side(-1) else if (on == On.BODY && link > 0) link--
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (on == On.FOOT) foot.step(1) else if (on == On.TOP) side(1) else if (on == On.BODY && link in 0 until links.size - 1 && links[link + 1].y1 < scroll.at - head + low) link++
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (e.repeatCount == 0) when (on) { On.HEAD -> details(); On.TOP -> spots.firstOrNull { it.key == lit }?.run?.invoke(); On.BODY -> links.getOrNull(link)?.let { go(it.at) }; On.FOOT -> foot.click(); On.NONE -> if (why != null) load() }
            KeyEvent.KEYCODE_SPACE -> { val by = (H - HEAD - 60f) * if (e.isShiftPressed) -1 else 1; scroll.glide((scroll.at + by).coerceIn(0f, scroll.end)); bars(by < 0 || scroll.at + by >= scroll.end); link = -1; if (on != On.NONE) on = On.BODY }
            KeyEvent.KEYCODE_T -> { scroll.glide(0f); bars(true); on = On.NONE }; KeyEvent.KEYCODE_B -> { scroll.glide(scroll.end); bars(true); on = On.NONE }
            KeyEvent.KEYCODE_DEL -> delete()
            KeyEvent.KEYCODE_N -> turn(1); KeyEvent.KEYCODE_P -> turn(-1)
            KeyEvent.KEYCODE_R, KeyEvent.KEYCODE_L, KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_I, KeyEvent.KEYCODE_W, KeyEvent.KEYCODE_U -> { val s = KeyEvent.keyCodeToString(code).takeLast(1); (acts().firstOrNull { it.letter == s && it.on } ?: return false).run() }
            else -> return false
        }
        invalidate(); return true
    }
    private fun side(way: Int) { val s = spots.firstOrNull { it.key == lit } ?: return; spots.filter { it.y0 == s.y0 && (it.x0 - s.x0) * way > 0 }.minByOrNull { abs(it.x0 - s.x0) }?.let(::stand) }
    override fun litActs(): Held? = if (on == On.TOP) spots.firstOrNull { it.key == lit }?.held?.invoke() else if (on == On.BODY) links.getOrNull(link)?.let { k -> Held(k.at.removePrefix("mailto:"), "", listOf(Act("Open", "arrow-square-out", "O") { go(k.at) }, Act("Copy", "copy", "C") { copy(k.at.removePrefix("mailto:")) }, Act("Share", "share-network") { start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, k.at), null)) })) } else null

    // ---- what can be done

    override fun acts(): List<Act> = buildList {
        if (l.out || l.role == Role.DRAFTS) { add(Act("Edit", "pencil-simple", "R") { edit() }); if (l.out && l.trouble.isNotEmpty()) add(Act("Send Again", "resend") { again() }) }
        else {
            add(Act("Reply", "arrow-bend-up-left", "R") { answer(1) }); if (many(box?.address.orEmpty())) add(Act("Reply All", "arrow-bend-double-up-left", "L") { answer(2) }); add(Act("Forward", "arrow-bend-up-right", "F") { answer(3) })
            add(Act("Mark Unread", "envelope-simple", "U") { act { Post.seen(listOf(it.copySeen()), false) }; pages.pop() })
            add(Act(if (l.flag) "Clear Flag" else "Flag", if (l.flag) "flag-off" else "flag", "W") { act { Post.flag(listOf(it), !it.flag) } })
            add(Act("File", "folder", "I") { pages.push(ShelfPage(context, l.box, "File Message", l.folder) { f -> away("Filed") { Post.move(listOf(l), f) } }) })
            add(Act(if (priority) "Remove Priority" else "Add Priority", if (priority) "rank-down" else "rank-up") { val p = !priority; priority = p; act { Store.of(context).dear(it.who.at, p) } })
            addAll(person(l.who).take(1))
            if (l.role == Role.SENT) add(Act("Edit and Resend", "pencil-simple") { edit() })
        }
        if (near().size > 1) { add(Act("Next", "next", "N") { turn(1) }); add(Act("Previous", "previous", "P") { turn(-1) }) }
        add(Act("Delete", "trash", "Del", last = true) { delete() })
    }
    private fun Letter.copySeen() = Letters.of(context).letter(id) ?: this
    private fun act(run: (Letter) -> Unit) { val x = l; Desk.work.execute { run(x); reload() } }
    private fun person(w: Whose): List<Act> { val one = known.takeIf { w.at == l.who.at } ?: People.of(context, w.at)?.id; return listOf(if (one != null) Act("View Contact", "contact-open") { Cards.view(pages, one) } else Act("Add to Contacts", "contact-add") { Cards.add(pages, w.at) }, Act("Compose", "note-pencil") { pages.push(WritePage(context, box?.id, to = listOf(w))) }, Act("Copy Address", "copy") { copy(w.at) }) }
    private fun copy(s: String) { Notices.copy(context, s); pages.toast.say("Copied") }
    private fun answer(how: Int) { val b = body ?: return pages.toast.say(why ?: "Not here yet"); pages.push(WritePage(context, l.box, l, b, how)) }
    private fun edit() { val b = body ?: return; pages.push(WritePage(context, l.box, l, b, 0)) }
    private fun again() { act { Post.again(it) }; pages.pop() }
    private fun turn(way: Int) { val n = near(); val at = n.indexOfFirst { it.id == l.id }; val to = n.getOrNull(at + way); if (at < 0 || to == null) pages.toast.say(if (way > 0) "No next message" else "No previous message") else pages.swap(LetterPage(context, to, near)) }
    private fun delete() = away("Deleted") { Post.delete(listOf(l)) }
    /** Gone from here at once; from its list, folded away, a moment after. */
    private fun away(said: String, run: () -> Unit) { val p = pages.beneath; pages.pop(); if (said == "Deleted" && p is Erases) p.postDelayed({ p.erase("mail${l.id}") }, 280) else { Desk.work.execute { run() }; pages.toast.say(said) } }

    private fun go(u: String) { if (u.startsWith("mailto:")) pages.push(WritePage.mailto(context, box?.id, Uri.parse(u))) else start(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addCategory(Intent.CATEGORY_BROWSABLE)) }
    private fun start(i: Intent) = try { context.startActivity(i, Go.plain()) } catch (e: Exception) { pages.toast.say("Nothing here opens this") }
    private fun bit(f: File, k: Kept) = Bit(Files.uri(f), k.piece.type.takeIf { it != "application/octet-stream" } ?: context.contentResolver.getType(Files.uri(f)) ?: k.piece.type, f.name)
    private fun open(k: Kept) = fetch(k) { Attached.open(pages, bit(it, k)) }
    private fun fetch(k: Kept) = fetch(k) {}
    private fun fetch(k: Kept, then: (File) -> Unit) {
        k.file?.let { then(it); return }; if (k.id in steps) return
        steps[k.id] = 0f; invalidate(); Post.fetch(l, k, { steps[k.id] = it; invalidate() }) { f ->
            steps -= k.id; if (f == null) pages.toast.say("Not downloaded") else { body = body?.let { b -> Body(b.text, b.html, b.pieces.map { if (it.id == k.id) Kept(k.id, k.piece, f) else it }) }; if (onTop) then(f) }; lay(); invalidate()
        }
    }
    private fun share(f: File, k: Kept) { val b = bit(f, k); start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(b.type).putExtra(Intent.EXTRA_STREAM, b.at).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) }
    override fun restyle() { super.restyle(); body?.let(::show); lay() }

    companion object { const val HEAD = 160f; const val RED = 0xFFEC5050.toInt() }
}
/** A list whose rows can be taken away from the page over it. */
interface Erases
