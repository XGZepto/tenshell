package dev.tenshell.hub

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import android.view.KeyEvent
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Entry
import dev.tenshell.kit.Foot
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Page
import dev.tenshell.kit.Pages
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.people.Asks
import dev.tenshell.people.Card
import dev.tenshell.people.ChoosePage
import dev.tenshell.pics.Media
import dev.tenshell.pics.PicturesPage
import dev.tenshell.pics.ViewPage
import dev.tenshell.system.Go
import dev.tenshell.texts.Files
import dev.tenshell.ui.Look
import java.io.File

/** Files attached to messages. */
object Attached {
    fun of(c: Context, u: Uri): Bit {
        val type = c.contentResolver.getType(u) ?: "application/octet-stream"
        val name = try { c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } } catch (e: Exception) { null }
        return Bit(u, type, name ?: if (type.startsWith("image/")) "Picture" else "File")
    }
    fun shot(c: Context, b: Bit, side: Int): Bitmap? = try { c.contentResolver.loadThumbnail(b.at, Size(side, side), null) } catch (e: Exception) {
        try {
            if (b.film) android.media.MediaMetadataRetriever().use { m -> m.setDataSource(c, b.at); m.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side, side) }
            else c.contentResolver.openInputStream(b.at)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = 4 }) }
        } catch (e: Exception) { null }
    }
    fun open(pages: Pages, b: Bit) {
        val c = pages.context
        if (b.picture) { pages.push(Media.loose(c, b.at, b.type).let { s -> ViewPage(c, s) { listOf(s) } }); return }
        try { c.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(b.at, b.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), Go.plain()) } catch (e: Exception) { pages.toast.say("Nothing here opens this file") }
    }
    /** Saves the file to the phone's Pictures, Movies or Downloads folder. */
    fun save(pages: Pages, b: Bit) = Desk.work.execute {
        val c = pages.context
        val ok = try {
            val to = c.contentResolver.insert(if (b.picture) MediaStore.Images.Media.EXTERNAL_CONTENT_URI else if (b.film) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Downloads.EXTERNAL_CONTENT_URI, android.content.ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, b.name); put(MediaStore.MediaColumns.MIME_TYPE, if (b.type.endsWith("*")) "image/jpeg" else b.type)
            })!!
            c.contentResolver.openInputStream(b.at)!!.use { i -> c.contentResolver.openOutputStream(to)!!.use { i.copyTo(it) } }; true
        } catch (e: Exception) { false }
        pages.post { pages.toast.say(if (ok) "Saved" else "Not saved") }
    }
    /** Copies a file we only have temporary access to. Files with lasting access are not copied. */
    fun keep(c: Context, u: Uri): Uri? {
        if (u.authority == MediaStore.AUTHORITY || u.authority == "mms" || u.authority == "dev.tenshell.files") return u
        return try {
            val b = of(c, u); val end = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(b.type); val name = b.name.replace('/', ' ').let { if (end == null || '.' in it) it else "$it.$end" }
            val f = fresh(c, name).let { if (it.exists()) fresh(c, "${System.currentTimeMillis()} $name") else it }
            c.contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }; Files.uri(f)
        } catch (e: Exception) { null }
    }
    /** A new file in our own storage that other apps may write or read. */
    fun fresh(c: Context, name: String) = File(File(c.filesDir, "attached").apply { mkdirs() }, name)
}

/** BlackBerry 10's "Attach" page, where you pick the kind of file. */
class AttachPage(context: Context, private val from: Page, private val got: (Uri) -> Unit) : ListPage(context) {
    override val name = "Attach"
    override val searches get() = false
    init {
        foot.set { start = Foot.Start.BACK; onStart = { pages.back() } }
        show(listOf(Kind("Picture", "image", "P") { pages.push(PicturesPage(context, false) { back(it[0]) }) }, Kind("Camera", "camera", "C") { Shots.take(context) { back(it) } }, Kind("Video", "film-strip", "V") { pages.push(PicturesPage(context, true) { back(it[0]) }) },
            Kind("Contact", "identification-card", "O") { pages.push(ChoosePage(context, "Contact", fit = { true }, stays = true) { p -> Desk.work.execute { val f = Attached.fresh(context, "${p.name.replace(Regex("[^\\p{L}\\p{N} ]"), "")}.vcf"); val at = Card.files(context, listOf(p.id)); if (at != null) { context.contentResolver.openInputStream(at)!!.use { i -> f.outputStream().use { i.copyTo(it) } }; post { back(Files.uri(f)) } } } }) },
            Kind("File", "file", "F") { (context as? Asks)?.ask(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)) { it.data?.let { u -> Desk.work.execute { val k = Attached.keep(context, u); post { if (k != null) back(k) else pages.toast.say("Can't open this file") } } } } }))
    }
    override fun came() { if (at == On.NONE && !isInTouchMode) light(rows.first().key) }
    private fun back(u: Uri) { pages.popTo(from); got(u) }
    override fun letter(code: Int, e: KeyEvent): Boolean { rows.firstOrNull { (it as? Kind)?.letter == e.unicodeChar.toChar().uppercase() }?.let { it.open(); return true }; return super.letter(code, e) }

    private class Kind(override val name: String, private val icon: String, val letter: String, private val go: () -> Unit) : Row("a $name", 106f) {
        override fun open() = go()
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val on = if (lit) Color.WHITE else l.colors.text
            Look.icon(c, icon, 52f, y + 52f, 60f, on); Type.name.typeface = Look.regular; Type.name.color = on; c.drawText(name, 112f, y + 64f, Type.name)
        }
    }
}

/** Opens the camera to take one picture and returns it. */
object Shots {
    fun take(c: Context, got: (Uri) -> Unit) {
        val f = Attached.fresh(c, "Photo ${android.text.format.DateFormat.format("yyyy-MM-dd kk.mm.ss", System.currentTimeMillis())}.jpg"); f.createNewFile(); val u = Files.uri(f)
        (c as? Asks)?.ask(Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, u).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = android.content.ClipData.newRawUri(null, u) }) { if (f.length() > 0) got(u) }
    }
}
