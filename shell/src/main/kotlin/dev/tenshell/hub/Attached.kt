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
        if (b.picture) { pages.push(PicturePage(c, b.at)); return }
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
        show(listOf(Kind("Picture", "image", "P") { pages.push(PicturesPage(context, false, ::back)) }, Kind("Camera", "camera", "C") { Shots.take(context) { back(it) } }, Kind("Video", "film-strip", "V") { pages.push(PicturesPage(context, true, ::back)) },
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

/** The phone's pictures or videos, four per row under month headings, with albums at the side. */
class PicturesPage(context: Context, private val film: Boolean, private val got: (Uri) -> Unit) : ListPage(context) {
    private class Shot(val id: Long, val at: Uri, val time: Long, val album: String, val long: Long)
    private var all = listOf<Shot>(); private var album: String? = null
    override val name get() = album ?: if (film) "Videos" else "Pictures"
    override val searches get() = false
    override val empty get() = if (film) "No Videos" else "No Pictures"
    private val shots = object : android.util.LruCache<Long, Bitmap>(160) {}
    private val asked = HashSet<Long>()
    init {
        foot.set {
            start = Foot.Start.PANEL; onStart = { slide(if (panelOut) 0f else OPEN) }
            left = Act("Albums", "images") { slide(OPEN) }; if (!film) middle = Act("Camera", "camera") { Shots.take(context) { u -> got(u) } }
        }
    }
    override val entry get() = album ?: ""
    override fun entries() = listOf(Entry("", "images", if (film) "All Videos" else "All Pictures") { album = null; list() }) + all.map { it.album }.filter { it.isNotEmpty() }.distinct().map { a -> Entry(a, "folder", a, "${all.count { it.album == a }}") { album = a; list() } }
    override fun came() = Desk.work.execute {
        val base = if (film) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val l = ArrayList<Shot>()
        try { context.contentResolver.query(base, arrayOf("_id", "date_added", "datetaken", "bucket_display_name") + if (film) arrayOf("duration") else emptyArray(), null, null, null)?.use { q ->
            while (q.moveToNext()) { val id = q.getLong(0); l += Shot(id, android.content.ContentUris.withAppendedId(base, id), q.getLong(2).takeIf { it > 0 } ?: (q.getLong(1) * 1000), q.getString(3).orEmpty(), if (film) q.getLong(4) else 0) }
        } } catch (e: Exception) { android.util.Log.w(dev.tenshell.system.TAG, "pictures", e) }
        val s = l.sortedByDescending { it.time }; post { all = s; list() }
    }
    private fun list() {
        val out = ArrayList<Row>(); val month = java.text.SimpleDateFormat("LLLL yyyy", resources.configuration.locales[0])
        for ((m, l) in all.filter { album == null || it.album == album }.groupBy { month.format(java.util.Date(it.time)) }) { out += dev.tenshell.kit.Band(m); for (four in l.chunked(4)) out += Strip(four) }
        show(out)
    }
    override fun restyle() { super.restyle(); invalidate() }

    private inner class Strip(val four: List<Shot>) : Row("s${four[0].id}", 180f) {
        override val own get() = true
        override val whole get() = false
        override val start get() = 0
        override val cells = four.map { s -> Act("Picture") { got(s.at) } }
        override fun cellAt(x: Float) = cells.getOrNull((x / 181f).toInt())
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            for ((n, s) in four.withIndex()) {
                val x = n * 181f; val b = shots.get(s.id)
                l.paint.color = if (l.colors.bright) 0xFFE6E6E6.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(x, y, x + 177f, y + 176f, l.paint)
                if (b != null) Type.face(c, b, x, y, 177f, 176f) else if (asked.add(s.id)) Desk.work.execute { val t = Attached.shot(context, Bit(s.at, if (film) "video/*" else "image/*", ""), 256); if (t != null) post { shots.put(s.id, t); invalidate() } }
                if (film) { Look.icon(c, "play-fill", x + 24f, y + 152f, 28f, Color.WHITE); Type.time.color = Color.WHITE; c.drawText(android.text.format.DateUtils.formatElapsedTime(s.long / 1000), x + 168f, y + 164f, Type.time) }
                if (l.pressedCell === cells[n]) { l.paint.color = 0x40000000; c.drawRect(x, y, x + 177f, y + 176f, l.paint) }
                if (l.lights(cells[n])) { l.paint.style = android.graphics.Paint.Style.STROKE; l.paint.strokeWidth = 8f; l.paint.color = Look.ACCENT; c.drawRect(x + 4f, y + 4f, x + 173f, y + 172f, l.paint); l.paint.style = android.graphics.Paint.Style.FILL }
            }
        }
    }
}
