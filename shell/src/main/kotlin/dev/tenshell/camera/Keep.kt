package dev.tenshell.camera

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Size
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Saves pictures and videos in DCIM/Camera, where every gallery finds them. */
internal object Keep {
    private val TAGS = listOf(
        ExifInterface.TAG_ORIENTATION, ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED, ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_ISO_SPEED_RATINGS, ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
    )

    /** The middle part of [w] by [h] with the sides [long] to [short]. */
    fun part(w: Int, h: Int, long: Int, short: Int): Rect {
        val a = maxOf(w, h); val b = minOf(w, h)
        val (x, y) = if (a * short > b * long) b * long / short to b else a to a * short / long
        val pw = if (w >= h) x else y; val ph = if (w >= h) y else x
        return Rect((w - pw) / 2, (h - ph) / 2, (w + pw) / 2, (h + ph) / 2)
    }

    /** Cuts a JPEG to the chosen shape. Returns it unchanged when it has that shape already. */
    fun cut(jpeg: ByteArray, long: Int, short: Int): ByteArray {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        val r = part(o.outWidth, o.outHeight, long, short)
        if (o.outWidth - r.width() + o.outHeight - r.height() < 24) return jpeg
        val all = BitmapRegionDecoder.newInstance(jpeg, 0, jpeg.size); val b = all.decodeRegion(r, null); all.recycle()
        return ByteArrayOutputStream(jpeg.size).also { b.compress(Bitmap.CompressFormat.JPEG, 95, it); b.recycle() }.toByteArray()
    }

    private fun row(c: Context, film: Boolean): Uri {
        val name = (if (film) "VID_" else "IMG_") + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return c.contentResolver.insert(if (film) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name + if (film) ".mp4" else ".jpg"); put(MediaStore.MediaColumns.MIME_TYPE, if (film) "video/mp4" else "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "DCIM/Camera"); put(MediaStore.MediaColumns.DATE_TAKEN, System.currentTimeMillis()); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw java.io.IOException("no room in the gallery")
    }
    fun show(c: Context, u: Uri) { c.contentResolver.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }
    fun drop(c: Context, u: Uri) { c.contentResolver.delete(u, null, null) }

    /** Saves the picture. [whole] is the camera's own JPEG, which has the date and the exposure. */
    fun picture(c: Context, jpeg: ByteArray, whole: ByteArray): Uri {
        val u = row(c, false)
        try { write(c, u, jpeg, whole); show(c, u) } catch (e: Exception) { drop(c, u); throw e }
        return u
    }
    fun write(c: Context, u: Uri, jpeg: ByteArray, whole: ByteArray) {
        c.contentResolver.openOutputStream(u, "wt")!!.use { it.write(jpeg) }
        if (jpeg === whole) return
        val from = ExifInterface(ByteArrayInputStream(whole))
        try { c.contentResolver.openFileDescriptor(u, "rw")!!.use { f -> ExifInterface(f.fileDescriptor).apply { TAGS.forEach { t -> from.getAttribute(t)?.let { setAttribute(t, it) } }; saveAttributes() } } }
        catch (e: java.io.IOException) { android.util.Log.w(Lens.TAG, "exif: $e") }
    }

    fun video(c: Context): Pair<Uri, ParcelFileDescriptor> { val u = row(c, true); return u to c.contentResolver.openFileDescriptor(u, "rw")!! }

    /** How a JPEG is turned, in degrees. */
    fun turned(jpeg: ByteArray) = when (ExifInterface(ByteArrayInputStream(jpeg)).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)) { ExifInterface.ORIENTATION_ROTATE_90 -> 90; ExifInterface.ORIENTATION_ROTATE_180 -> 180; ExifInterface.ORIENTATION_ROTATE_270 -> 270; else -> 0 }
    /** A small copy of a JPEG, turned by [turn] degrees and at least [side] px on its short side. */
    fun small(jpeg: ByteArray, side: Int, turn: Int): Bitmap {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        o.inJustDecodeBounds = false; o.inSampleSize = 1; while (minOf(o.outWidth, o.outHeight) / (o.inSampleSize * 2) >= side) o.inSampleSize *= 2
        val b = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, o)
        return if (turn == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { setRotate(turn.toFloat()) }, true)
    }

    /** The newest picture or video in the camera folder. */
    fun last(c: Context): Pair<Uri, Bitmap?>? = try {
        val files = MediaStore.Files.getContentUri("external")
        c.contentResolver.query(files, arrayOf("_id", "media_type"), android.os.Bundle().apply {
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "media_type in (1,3) and relative_path like 'DCIM/Camera%'")
            putString(android.content.ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "date_added desc"); putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, 1)
        }, null)?.use { q -> if (!q.moveToFirst()) null else (if (q.getInt(1) == 3) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI).buildUpon().appendPath(q.getString(0)).build().let { it to thumb(c, it) } }
    } catch (e: RuntimeException) { null }
    fun thumb(c: Context, u: Uri): Bitmap? = try { c.contentResolver.loadThumbnail(u, Size(192, 192), null) } catch (e: java.io.IOException) { null }
}
