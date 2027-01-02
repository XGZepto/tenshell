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
 * Colors, fonts and images. An image or font placed in [ORIGINALS] replaces ours:
 * icons/NAME.png (white on clear), apps/PACKAGE.png, fonts/NAME.ttf, wallpaper.png.
 */
object Look {
    const val ORIGINALS = "/system_ext/media/tenshell"
    /** Android's font scale that matches BlackBerry's 8 point size. */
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
    /** The lock screen clock font, which BlackBerry uses only there. */
    lateinit var clock: TextPaint; private set
    private var narrow = false; private var tall = 1f
    private var ready = false

    /** The Font Size setting: 1 at BlackBerry's 8 points, 0.625 to 2.25 for its 5 to 18. */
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
        wallpaper = chosen(context).let { if (it.canRead()) hard(it) else null } ?: picture("wallpaper")
        val own = File("$ORIGINALS/fonts/clock.ttf"); narrow = own.canRead()
        clock = text(100f, if (narrow) face("clock", R.font.source_light) else light, Color.WHITE)
        tall = android.graphics.Rect().let { clock.getTextBounds("0", 0, 1, it); it.height() / 100f }
    }

    /** Draws a time with digits [high] px tall from [x] and returns the end x. The colon is centered. */
    fun time(c: Canvas, t: String, x: Float, base: Float, high: Float): Float {
        clock.textSize = high / tall
        val b = android.graphics.Rect(); clock.getTextBounds(t, 0, 1, b); var at = x - b.left
        for (d in t) { c.drawText(d.toString(), at, if (d == ':' && !narrow) base - high * .145f else base, clock); at += clock.measureText(d.toString()) }
        return at
    }

    /** A text paint that follows the Font Size. */
    fun words(size: Float, face: Typeface, color: Int, align: Paint.Align = Paint.Align.LEFT) = text(size * scale, face, color, align)

    fun text(size: Float, face: Typeface, color: Int, align: Paint.Align = Paint.Align.LEFT) =
        TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { textSize = size; typeface = face; this.color = color; textAlign = align; hinting = Paint.HINTING_OFF; isLinearText = true }

    /** The line under a title, a gradient from dark accent to accent. */
    fun line(c: Canvas, y0: Float, y1: Float, wide: Float = 720f) = c.drawRect(0f, y0, wide, y1, under)
    private val under = Paint().apply { shader = android.graphics.LinearGradient(0f, 0f, 720f, 0f, FOCUS, ACCENT, android.graphics.Shader.TileMode.CLAMP) }

    /** Sets the Android wallpaper too. It shows before the home screen loads and behind some apps. */
    fun paper(context: Context) = Thread {
        val file = File("$ORIGINALS/wallpaper.png"); val now = file.lastModified(); val kept = context.getSharedPreferences("look", 0)
        if (kept.getLong("paper", -1) == now || chosen(context).exists()) return@Thread
        val m = android.app.WallpaperManager.getInstance(context)
        try { if (file.canRead()) file.inputStream().use { m.setStream(it) } else m.setBitmap(Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }); kept.edit().putLong("paper", now).apply() }
        catch (e: java.io.IOException) { android.util.Log.w("TenShell", "wallpaper: $e") }
    }.start()

    /** The wallpaper set from Pictures or another app. It is used instead of the original one, also before the first unlock. */
    private fun chosen(c: Context) = File(c.createDeviceProtectedStorageContext().filesDir, "wallpaper.png")
    fun ownPaper(c: Context) = chosen(c).exists()
    /** Sets a 720 by 720 wallpaper for the home and lock screens, or the original one with null. [tell]: set Android's wallpaper too. */
    fun paper(c: Context, b: Bitmap?, tell: Boolean = true) {
        val f = chosen(c)
        if (b == null) f.delete() else { val t = File(f.path + ".new"); t.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; t.renameTo(f) }
        wallpaper = if (b == null) picture("wallpaper") else hard(f)
        if (!tell) return
        val m = android.app.WallpaperManager.getInstance(c); val kept = c.getSharedPreferences("look", 0)
        try { val all = File("$ORIGINALS/wallpaper.png"); val n = if (b != null) m.setBitmap(b, null, true, BOTH) else if (all.canRead()) all.inputStream().use { m.setStream(it, null, true, BOTH) } else m.setBitmap(Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }, null, true, BOTH); kept.edit().putInt("paper id", n).apply() }
        catch (e: java.io.IOException) { android.util.Log.w("TenShell", "wallpaper: $e") }
    }
    private const val BOTH = android.app.WallpaperManager.FLAG_SYSTEM or android.app.WallpaperManager.FLAG_LOCK
    /** Another app set Android's wallpaper, so home and the lock screen use it too. */
    fun paperHeard(c: Context) {
        val m = android.app.WallpaperManager.getInstance(c); val n = m.getWallpaperId(android.app.WallpaperManager.FLAG_SYSTEM); val kept = c.getSharedPreferences("look", 0)
        if (n <= 0 || n == kept.getInt("paper id", 0)) return
        val first = !kept.contains("paper id"); kept.edit().putInt("paper id", n).apply(); if (first && !ownPaper(c)) return
        val b = try { (m.getDrawable(android.app.WallpaperManager.FLAG_SYSTEM) as? android.graphics.drawable.BitmapDrawable)?.bitmap } catch (e: RuntimeException) { android.util.Log.w("TenShell", "wallpaper: $e"); null } ?: return
        paper(c, cover(b), false)
    }
    /** The middle of a picture as a 720 by 720 wallpaper. */
    fun cover(b: Bitmap): Bitmap { val s = minOf(b.width, b.height); val soft = if (b.config == Bitmap.Config.HARDWARE) b.copy(Bitmap.Config.ARGB_8888, false) else b; return Bitmap.createScaledBitmap(Bitmap.createBitmap(soft, (b.width - s) / 2, (b.height - s) / 2, s, s), 720, 720, true) }

    private fun hard(f: File): Bitmap? = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.HARDWARE })
    private fun picture(name: String): Bitmap? = File("$ORIGINALS/$name.png").let { if (it.canRead()) hard(it) else null }

    fun appIcon(packageName: String): Bitmap? = picture("apps/$packageName")

    private val originals = HashMap<String, Bitmap?>()
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()

    /** Draws a one color icon of [size] centered at (x, y). */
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

    /** Draws an action icon at (x, y) at the BlackBerry 10 Classic size, 0.8 of the original image. */
    fun mark(c: Canvas, name: String, x: Float, y: Float, color: Int, alpha: Float = 1f) {
        val original = originals.getOrPut("mark/$name") { picture("marks/" + name.removeSuffix("-fill").removeSuffix("-bold")) } ?: return icon(c, name, x, y, 58f, color, alpha)
        ink.color = Color.BLACK; ink.alpha = (alpha * 255).toInt(); ink.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        val w = original.width * .4f; val h = original.height * .4f; box.set(x - w, y - h, x + w, y + h); c.drawBitmap(original, null, box, ink); ink.colorFilter = null
    }
    /** Draws a Quick Settings icon, full size as in BlackBerry 10. */
    fun tile(c: Canvas, name: String, x: Float, y: Float, color: Int, part: Float = 1f) {
        val original = originals.getOrPut("mark/$name") { picture("marks/$name") } ?: return icon(c, name, x, y, 64f * part, color)
        ink.color = Color.BLACK; ink.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        val w = original.width * part / 2; box.set(x - w, y - w, x + w, y + w); c.drawBitmap(original, null, box, ink); ink.colorFilter = null
    }
    /** Our closest icon for each BlackBerry 10 action icon name. */
    private val NEAR = mapOf("corner-select" to "list-checks", "qs-settings" to "gear-fill", "qs-mobile" to "cell-tower", "qs-wifi" to "wifi-high", "qs-flashlight" to "lightbulb-fill", "qs-alarm" to "alarm-fill", "qs-notifications" to "bell-fill",
        "qs-bluetooth" to "bluetooth", "qs-saving" to "battery-vertical-full-fill", "qs-monitor" to "chart-line-up", "qs-brightness" to "sun-fill", "qs-airplane" to "airplane-tilt-fill", "qs-nfc" to "contactless-payment", "qs-hotspot" to "broadcast", "qs-location" to "map-pin-fill",
        "restore" to "arrow-counter-clockwise", "rearrange" to "arrows-down-up", "prior-read" to "envelope-open", "prior-unread" to "envelope-simple", "prior-delete" to "trash", "by-sender" to "magnifying-glass", "flag-off" to "flag", "rank-up" to "star", "rank-down" to "star-fill",
        "refresh" to "arrow-counter-clockwise", "resend" to "paper-plane-right", "contact-add" to "user-plus", "contact-open" to "user", "contact-share" to "share-network", "contact-new" to "user-plus", "link-add" to "link", "save" to "floppy-disk",
        "bcc-add" to "user-plus", "bcc-remove" to "minus", "importance" to "exclamation-mark-bold", "previous" to "caret-up", "next" to "caret-down", "favourite-add" to "star", "favourite-remove" to "star-fill", "voicemail-add" to "voicemail",
        "clear" to "trash", "cancel" to "prohibit", "mail-accounts" to "at", "picture-add" to "image", "picture-remove" to "trash")

    /** Draws an alpha mask bitmap in one color. */
    fun glyph(c: Canvas, b: Bitmap, x: Float, y: Float, size: Float, color: Int) {
        ink.color = Color.BLACK; ink.colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        box.set(x - size / 2, y - size / 2, x + size / 2, y + size / 2); c.drawBitmap(b, null, box, ink); ink.colorFilter = null
    }

    private val star = Paint(Paint.ANTI_ALIAS_FLAG)
    /** The BlackBerry 10 red star for new items. */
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
    /** Colors for a contact page, slightly darker than a list in the light theme. */
    fun soft(c: Colors) = if (c.bright) Colors(0xFFFAFAFA.toInt(), c.chrome, c.text, c.second, 0xFFE1E1E1.toInt(), 0xFFC2C2C2.toInt(), c.scroll, c.pressed) else c
    private val DARK = Colors(0xFF000000.toInt(), 0xFF282828.toInt(), 0xFFFAFAFA.toInt(), 0xFF969696.toInt(), 0xFF262626.toInt(), 0xFF3C3C3C.toInt(), 0x24FFFFFF, 0xFF0B2A38.toInt())
}
