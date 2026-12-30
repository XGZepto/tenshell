package dev.tenshell.hub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.Icon
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** The mark an app puts on its notifications stands for it in the Hub, and the colour it gives them. */
object Glyphs {
    private val made = ConcurrentHashMap<String, Any>()
    private fun file(c: Context, app: String) = File(File(c.filesDir, "glyphs").apply { mkdirs() }, app)

    fun of(c: Context, app: String, icon: Icon? = null): Bitmap? {
        (made[app] as? Bitmap)?.let { return it }
        if (icon != null) try {
            icon.loadDrawable(c)?.let { d ->
                val b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888); d.setBounds(12, 12, 84, 84); d.draw(Canvas(b))
                made[app] = b; file(c, app).outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }; return b
            }
        } catch (e: Exception) {}
        if (!made.containsKey(app)) made[app] = BitmapFactory.decodeFile(file(c, app).path) ?: Unit
        return made[app] as? Bitmap
    }

    /** BlackBerry's account colours; an app keeps the one it got first, or its own. */
    private val COLOURS = intArrayOf(0xFF0092CC.toInt(), 0xFF96B800.toInt(), 0xFFCC3F10.toInt(), 0xFF9C5BCD.toInt(), 0xFFF7B300.toInt(), 0xFF00A890.toInt(), 0xFFD15AA0.toInt(), 0xFF7A7A7A.toInt())
    fun colour(c: Context, app: String): Int = c.getSharedPreferences("colours", 0).let { p -> p.getInt(app, 0).takeIf { it != 0 } ?: COLOURS[p.all.size % COLOURS.size].also { v -> p.edit().putInt(app, v).apply() } }
    fun colour(c: Context, app: String, own: Int) { if (own != 0 && own != -1) c.getSharedPreferences("colours", 0).edit().putInt(app, own or (0xFF shl 24)).apply() }
}
