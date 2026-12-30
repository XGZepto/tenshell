package dev.tenshell.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import dev.tenshell.R
import java.io.File

/**
 * Colours, type and pictures. A picture or typeface placed in [ORIGINALS] stands in for ours:
 * icons/NAME.png (white on clear), apps/PACKAGE.png, fonts/NAME.ttf, wallpaper.png.
 */
object Look {
    const val ORIGINALS = "/system_ext/media/tenshell"
    /** Android's font scale at BlackBerry's 8 points. */
    private const val NORMAL = 1.3f
    const val ACCENT = 0xFF0092CC.toInt()
    const val FOCUS = 0xFF087099.toInt()

    lateinit var light: Typeface; private set
    lateinit var regular: Typeface; private set
    lateinit var semibold: Typeface; private set
    lateinit var bold: Typeface; private set
    lateinit var lightItalic: Typeface; private set
    lateinit var italic: Typeface; private set
    var wallpaper: Bitmap? = null; private set
    /** The lock screen's time: BlackBerry has a typeface for it alone. */
    lateinit var clock: TextPaint; private set
    private var narrow = false; private var tall = 1f
    private var ready = false

    /** The phone's Font Size: 1 at BlackBerry's 8 points, 0.625 to 2.25 for its 5 to 18. */
    var scale = 1f; private set

    fun load(context: Context) {
        scale = context.resources.configuration.fontScale / NORMAL
        if (ready) return
        ready = true
        fun face(name: String, own: Int): Typeface {
            val file = File("$ORIGINALS/fonts/$name.ttf")
            return try { if (file.canRead()) Typeface.createFromFile(file) else context.resources.getFont(own) }
            catch (e: RuntimeException) { context.resources.getFont(own) }
        }
        light = face("light", R.font.source_light); regular = face("regular", R.font.source_regular)
        semibold = face("semibold", R.font.source_semibold); bold = face("bold", R.font.source_bold)
        lightItalic = face("light_italic", R.font.source_light_italic); italic = face("italic", R.font.source_italic)
        wallpaper = picture("wallpaper")
        val own = File("$ORIGINALS/fonts/clock.ttf"); narrow = own.canRead()
        clock = text(100f, if (narrow) face("clock", R.font.source_light) else light, Color.WHITE)
        tall = android.graphics.Rect().let { clock.getTextBounds("0", 0, 1, it); it.height() / 100f }
    }

    /** A time whose figures are [high] px tall and begin at [x]; gives where they end. The colon stands in their middle. */
    fun time(c: Canvas, t: String, x: Float, base: Float, high: Float): Float {
        clock.textSize = high / tall
        val b = android.graphics.Rect(); clock.getTextBounds(t, 0, 1, b); var at = x - b.left
        for (d in t) { c.drawText(d.toString(), at, if (d == ':' && !narrow) base - high * .145f else base, clock); at += clock.measureText(d.toString()) }
        return at
    }

    /** Type that follows the Font Size. */
    fun words(size: Float, face: Typeface, color: Int, align: Paint.Align = Paint.Align.LEFT) = text(size * scale, face, color, align)

    fun text(size: Float, face: Typeface, color: Int, align: Paint.Align = Paint.Align.LEFT) =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textSize = size; typeface = face; this.color = color; textAlign = align; hinting = Paint.HINTING_OFF; isLinearText = true }

    /** The line under a title: from the deep accent at the left to the accent. */
    fun line(c: Canvas, y0: Float, y1: Float, wide: Float = 720f) = c.drawRect(0f, y0, wide, y1, under)
    private val under = Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 720f, 0f, FOCUS, ACCENT, android.graphics.Shader.TileMode.CLAMP) }

    /** Android's own wallpaper is ours too: it is what shows before home stands, and behind some apps. */
    fun paper(context: Context) = Thread {
        val file = File("$ORIGINALS/wallpaper.png"); val now = file.lastModified(); val kept = context.getSharedPreferences("look", 0)
        if (kept.getLong("paper", -1) == now) return@Thread
        val m = android.app.WallpaperManager.getInstance(context)
        try { if (file.canRead()) file.inputStream().use { m.setStream(it) } else m.setBitmap(Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }); kept.edit().putLong("paper", now).apply() }
        catch (e: java.io.IOException) { android.util.Log.w("TenShell", "wallpaper: $e") }
    }.start()

    private fun picture(name: String): Bitmap? = File("$ORIGINALS/$name.png").let {
        if (it.canRead()) BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE }) else null
    }

    fun appIcon(packageName: String): Bitmap? = picture("apps/$packageName")

    private val originals = HashMap<String, Bitmap?>()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()

    /** An icon in a square of [size] about (x, y), in one colour. */
    fun icon(c: Canvas, of: String, x: Float, y: Float, size: Float, color: Int, alpha: Float = 1f) {
        val name = NEAR[of] ?: of
        val original = originals.getOrPut(name) { picture("icons/" + name.removeSuffix("-fill")) }
        if (original != null) {
            ink.color = Color.BLACK; ink.alpha = (alpha * 255).toInt()
            ink.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
            box.set(x - size / 2, y - size / 2, x + size / 2, y + size / 2)
            c.drawBitmap(original, null, box, ink)
            ink.colorFilter = null
            return
        }
        val path = Icons.path(name) ?: Icons.path(name.removeSuffix("-fill")) ?: return
        ink.color = color; ink.alpha = (Color.alpha(color) * alpha).toInt()
        c.save(); c.translate(x - size / 2, y - size / 2); c.scale(size / 256f, size / 256f)
        c.drawPath(path, ink); c.restore()
    }

    /** An action's icon about (x, y), as large as BB10 has them on the Classic: its drawings at eight tenths. */
    fun mark(c: Canvas, name: String, x: Float, y: Float, color: Int, alpha: Float = 1f) {
        val original = originals.getOrPut("mark/$name") { picture("marks/" + name.removeSuffix("-fill").removeSuffix("-bold")) } ?: return icon(c, name, x, y, 58f, color, alpha)
        ink.color = Color.BLACK; ink.alpha = (alpha * 255).toInt(); ink.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        val w = original.width * .4f; val h = original.height * .4f; box.set(x - w, y - h, x + w, y + h); c.drawBitmap(original, null, box, ink); ink.colorFilter = null
    }
    /** A switch's icon in Quick Settings, where BB10 has them at their full size. */
    fun tile(c: Canvas, name: String, x: Float, y: Float, color: Int, part: Float = 1f) {
        val original = originals.getOrPut("mark/$name") { picture("marks/$name") } ?: return icon(c, name, x, y, 64f * part, color)
        ink.color = Color.BLACK; ink.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        val w = original.width * part / 2; box.set(x - w, y - w, x + w, y + w); c.drawBitmap(original, null, box, ink); ink.colorFilter = null
    }
    /** The nearest of our own icons where BB10 has one of its own for the action. */
    private val NEAR = mapOf("corner-select" to "list-checks", "qs-settings" to "gear-fill", "qs-mobile" to "cell-tower", "qs-wifi" to "wifi-high", "qs-flashlight" to "lightbulb-fill", "qs-alarm" to "alarm-fill", "qs-notifications" to "bell-fill",
        "qs-bluetooth" to "bluetooth", "qs-saving" to "battery-vertical-full-fill", "qs-monitor" to "chart-line-up", "qs-brightness" to "sun-fill", "qs-airplane" to "airplane-tilt-fill", "qs-nfc" to "contactless-payment", "qs-hotspot" to "broadcast", "qs-location" to "map-pin-fill",
        "restore" to "arrow-counter-clockwise", "rearrange" to "arrows-down-up", "prior-read" to "envelope-open", "prior-unread" to "envelope-simple", "prior-delete" to "trash", "by-sender" to "magnifying-glass", "flag-off" to "flag", "rank-up" to "star", "rank-down" to "star-fill",
        "refresh" to "arrow-counter-clockwise", "resend" to "paper-plane-right", "contact-add" to "user-plus", "contact-open" to "user", "contact-share" to "share-network", "contact-new" to "user-plus", "link-add" to "link", "save" to "floppy-disk",
        "bcc-add" to "user-plus", "bcc-remove" to "minus", "importance" to "exclamation-mark-bold", "previous" to "caret-up", "next" to "caret-down", "favourite-add" to "star", "favourite-remove" to "star-fill", "voicemail-add" to "voicemail",
        "clear" to "trash", "cancel" to "prohibit", "mail-accounts" to "at", "picture-add" to "image", "picture-remove" to "trash")

    /** A shape that is only its alpha, in one colour. */
    fun glyph(c: Canvas, b: Bitmap, x: Float, y: Float, size: Float, color: Int) {
        ink.color = Color.BLACK; ink.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        box.set(x - size / 2, y - size / 2, x + size / 2, y + size / 2); c.drawBitmap(b, null, box, ink); ink.colorFilter = null
    }

    private val star = Paint(Paint.ANTI_ALIAS_FLAG)
    /** BB10's red star: something new. */
    fun spark(c: Canvas, x: Float, y: Float, r: Float) {
        star.color = 0xFFE8302F.toInt(); c.drawCircle(x, y, r, star); star.color = Color.WHITE
        for (i in 0 until 5) { c.save(); c.rotate(i * 72f, x, y); c.drawRect(x - r * .1f, y - r * .67f, x + r * .1f, y, star); c.restore() }
    }

    fun fade(color: Int, by: Float) = (color and 0xFFFFFF) or ((Color.alpha(color) * by).toInt() shl 24)
    fun mix(a: Int, b: Int, t: Float): Int { fun m(s: Int): Int { val u = (a shr s) and 255; val v = (b shr s) and 255; return (u + (v - u) * t).toInt() shl s }; return m(24) or m(16) or m(8) or m(0) }
    fun short(s: CharSequence, p: TextPaint, room: Float): CharSequence = android.text.TextUtils.ellipsize(s, p, room, android.text.TextUtils.TruncateAt.END)

    fun colors(context: Context) =
        if (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) DARK else BRIGHT

    class Colors(val surface: Int, val chrome: Int, val text: Int, val second: Int, val rule: Int, val bandRule: Int, val scroll: Int, val pressed: Int) { val bright get() = Color.blue(surface) > 128 }
    private val BRIGHT = Colors(-1, 0xFFF0F0F0.toInt(), 0xFF262626.toInt(), 0xFF646464.toInt(), 0xFFE6E6E6.toInt(), 0xFFCCCCCC.toInt(), 0x24000000, 0xFFDCEEF6.toInt())
    /** A contact's page is a shade darker than a list. */
    fun soft(c: Colors) = if (c.bright) Colors(0xFFFAFAFA.toInt(), c.chrome, c.text, c.second, 0xFFE1E1E1.toInt(), 0xFFC2C2C2.toInt(), c.scroll, c.pressed) else c
    private val DARK = Colors(0xFF000000.toInt(), 0xFF282828.toInt(), 0xFFFAFAFA.toInt(), 0xFF969696.toInt(), 0xFF262626.toInt(), 0xFF3C3C3C.toInt(), 0x24FFFFFF, 0xFF0B2A38.toInt())
}
