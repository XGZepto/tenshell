package dev.tenshell.pics

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.util.LruCache
import android.util.Size
import dev.tenshell.kit.Desk
import dev.tenshell.system.TAG
import java.util.concurrent.Executors

/** A picture or video. [time] is when it was taken. [turn] is the rotation stored with it, in degrees. */
data class Shot(
    val id: Long, val uri: Uri, val film: Boolean, val name: String, val type: String, val time: Long, val album: String, val albumId: Long, val folder: String,
    val w: Int = 0, val h: Int = 0, val turn: Int = 0, val size: Long = 0, val long: Long = 0, val star: Boolean = false, val changed: Long = 0,
) {
    val key get() = if (id >= 0) "$id" else uri.toString()
    /** Whether it is in the phone's storage, and not only opened from another app. */
    val ours get() = id >= 0
    val turns get() = ours && !film && type == "image/jpeg"
}

class Album(val id: Long, val name: String, val folder: String, val shots: List<Shot>) {
    val counts: String get() = counts(shots)
    companion object {
        fun counts(l: List<Shot>): String {
            val v = l.count { it.film }; val p = l.size - v
            return listOfNotNull(if (p == 1) "1 picture" else if (p > 0) "$p pictures" else null, if (v == 1) "1 video" else if (v > 0) "$v videos" else null).joinToString(", ").ifEmpty { "Empty" }
        }
    }
}

/** The pictures and videos on the phone, newest first. */
object Media {
    var all = listOf<Shot>(); private set
    var trash = listOf<Shot>(); private set
    var ready = false; private set
    private val hears = LinkedHashSet<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private var watch: ContentObserver? = null
    private lateinit var app: Context

    fun hear(c: Context, f: () -> Unit) {
        app = c.applicationContext; hears += f
        if (watch == null) watch = object : ContentObserver(main) { override fun onChange(self: Boolean) { main.removeCallbacks(again); main.postDelayed(again, 300) } }.also { app.contentResolver.registerContentObserver(FILES, true, it) }
        load()
    }
    fun unhear(f: () -> Unit) { hears -= f; if (hears.isEmpty()) { watch?.let { app.contentResolver.unregisterContentObserver(it) }; watch = null } }
    private val again = Runnable { load() }
    private fun load() = Desk.work.execute {
        val a = read(app, MediaStore.MATCH_EXCLUDE); val t = read(app, MediaStore.MATCH_ONLY)
        main.post { if (a != null && (!ready || a != all || t.orEmpty() != trash)) { all = a; trash = t.orEmpty(); ready = true; hears.toList().forEach { it() } } }
    }

    private val FILES: Uri = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL)
    private val WANT = arrayOf(FileColumns._ID, FileColumns.MEDIA_TYPE, FileColumns.DISPLAY_NAME, FileColumns.MIME_TYPE, FileColumns.DATE_TAKEN, FileColumns.DATE_MODIFIED, FileColumns.BUCKET_DISPLAY_NAME, FileColumns.BUCKET_ID, FileColumns.RELATIVE_PATH,
        FileColumns.WIDTH, FileColumns.HEIGHT, FileColumns.ORIENTATION, FileColumns.SIZE, FileColumns.DURATION, FileColumns.IS_FAVORITE, FileColumns.DATE_ADDED)
    private fun read(c: Context, trashed: Int): List<Shot>? = try {
        c.contentResolver.query(FILES, WANT, Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "media_type in (${FileColumns.MEDIA_TYPE_IMAGE},${FileColumns.MEDIA_TYPE_VIDEO})"); putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, trashed)
        }, null)?.use { q -> buildList {
            while (q.moveToNext()) {
                val film = q.getInt(1) == FileColumns.MEDIA_TYPE_VIDEO; val id = q.getLong(0); val folder = q.getString(8).orEmpty()
                add(Shot(id, ContentUris.withAppendedId(if (film) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id), film, q.getString(2).orEmpty(), q.getString(3).orEmpty(),
                    q.getLong(4).takeIf { it > 0 } ?: (minOf(q.getLong(5), q.getLong(15)) * 1000), q.getString(6) ?: folder.trimEnd('/').substringAfterLast('/').ifEmpty { "Phone" }, q.getLong(7), folder,
                    q.getInt(9), q.getInt(10), q.getInt(11), q.getLong(12), q.getLong(13), q.getInt(14) == 1, q.getLong(5)))
            }
        } }?.sortedWith(compareByDescending<Shot> { it.time }.thenByDescending { it.id })
    } catch (e: Exception) { android.util.Log.w(TAG, "pictures", e); null }

    /** Albums with the newest first, and the camera's album before all others. */
    fun albums(of: List<Shot> = all) = of.groupBy { it.albumId }.map { (id, l) -> Album(id, l[0].album, l[0].folder, l) }.sortedBy { if (it.folder.startsWith("DCIM/Camera")) 0 else 1 }

    /** Opens a picture from another app, which may not be in the phone's storage. */
    fun loose(c: Context, u: Uri, type: String?): Shot {
        val t = type?.takeIf { !it.endsWith("*") } ?: c.contentResolver.getType(u) ?: type ?: "image/*"
        var name = u.lastPathSegment?.substringAfterLast('/').orEmpty(); var size = 0L
        try { c.contentResolver.query(u, arrayOf("_display_name", "_size"), null, null, null)?.use { if (it.moveToFirst()) { name = it.getString(0) ?: name; size = it.getLong(1) } } } catch (e: Exception) {}
        return Shot(-1, u, t.startsWith("video/"), name, t, 0, "", 0, "", size = size)
    }

    // ---- Changes. Each returns on the main thread, with false when it did not work.

    private fun change(c: Context, l: List<Shot>, then: (Boolean) -> Unit, by: (ContentResolver, Shot) -> Int) = Desk.work.execute {
        var ok = true
        for (s in l) try { if (by(c.contentResolver, s) == 0) ok = false } catch (e: Exception) { android.util.Log.w(TAG, "picture", e); ok = false }
        main.post { load(); then(ok) }
    }
    private fun values(key: String, v: Int) = ContentValues().apply { put(key, v) }
    fun star(c: Context, l: List<Shot>, on: Boolean, then: (Boolean) -> Unit) = change(c, l, then) { r, s -> r.update(s.uri, values(MediaStore.MediaColumns.IS_FAVORITE, if (on) 1 else 0), null, null) }
    fun bin(c: Context, l: List<Shot>, on: Boolean, then: (Boolean) -> Unit) = change(c, l, then) { r, s -> r.update(s.uri, values(MediaStore.MediaColumns.IS_TRASHED, if (on) 1 else 0), Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }) }
    fun drop(c: Context, l: List<Shot>, then: (Boolean) -> Unit) = change(c, l, then) { r, s -> r.delete(s.uri, Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) }) }
    fun move(c: Context, l: List<Shot>, folder: String, then: (Boolean) -> Unit) = change(c, l, then) { r, s -> r.update(s.uri, ContentValues().apply { put(MediaStore.MediaColumns.RELATIVE_PATH, folder) }, null, null) }
    fun name(c: Context, s: Shot, name: String, then: (Boolean) -> Unit) = change(c, listOf(s), then) { r, _ -> r.update(s.uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }, null, null) }
    /** Turns a JPEG a quarter to the right. Only the rotation stored in the file changes. */
    fun turn(c: Context, s: Shot, then: (Boolean) -> Unit) = change(c, listOf(s), then) { r, _ ->
        r.openFileDescriptor(s.uri, "rw")!!.use { f -> ExifInterface(f.fileDescriptor).apply { setAttribute(ExifInterface.TAG_ORIENTATION, turned(getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)).toString()); saveAttributes() } }
        r.update(s.uri, ContentValues().apply { put(MediaStore.MediaColumns.DATE_MODIFIED, System.currentTimeMillis() / 1000) }, null, null)
        android.media.MediaScannerConnection.scanFile(c, arrayOf("/storage/emulated/0/${s.folder}${s.name}"), null, null); 1
    }
}

/** The EXIF orientation after a quarter turn to the right. 2, 4, 5 and 7 are mirrored. */
fun turned(from: Int) = when (from) { 6 -> 3; 3 -> 8; 8 -> 1; 2 -> 7; 7 -> 4; 4 -> 5; 5 -> 2; else -> 6 }

/** Small pictures for the grid. The ones asked for last are read first. */
object Thumbs {
    private val kept = object : LruCache<String, Bitmap>(72 shl 20) { override fun sizeOf(k: String, b: Bitmap) = b.byteCount }
    private val bad = HashSet<String>()
    private val wait = ArrayDeque<Pair<Shot, () -> Unit>>(); private val asked = HashSet<String>()
    private val desk = Executors.newFixedThreadPool(3); private val main = Handler(Looper.getMainLooper())
    private fun key(s: Shot) = "${s.key} ${s.changed}"
    fun of(c: Context, s: Shot, came: () -> Unit): Bitmap? {
        val k = key(s); kept[k]?.let { return it }
        if (k in bad || k in asked) return null
        asked += k; synchronized(wait) { wait.addLast(s to came); if (wait.size > 80) asked -= key(wait.removeFirst().first) }
        val app = c.applicationContext
        desk.execute {
            val (one, tell) = synchronized(wait) { wait.removeLastOrNull() } ?: return@execute
            val b = try { app.contentResolver.loadThumbnail(one.uri, Size(256, 256), null) } catch (e: Exception) { null }
            main.post { val q = key(one); asked -= q; if (b != null) kept.put(q, b) else bad += q; tell() }
        }
        return null
    }
}
