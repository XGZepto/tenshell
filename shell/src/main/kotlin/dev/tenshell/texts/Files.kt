package dev.tenshell.texts

import android.content.ContentProvider
import android.content.ContentValues
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import android.database.MatrixCursor
import android.provider.OpenableColumns
import java.io.File
import java.io.FileNotFoundException

/** Lends single files to the phone's own services and to apps we hand them to. */
class Files : ContentProvider() {
    private fun file(u: Uri): File {
        val c = context!!; val f = File(c.dataDir, u.path!!.removePrefix("/")).canonicalFile
        if (listOf(c.cacheDir, c.filesDir).none { f.path.startsWith(it.canonicalPath + "/") }) throw FileNotFoundException()
        return f
    }
    override fun onCreate() = true
    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.parseMode(mode))
    override fun getType(u: Uri): String = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file(u).extension.lowercase()) ?: "application/octet-stream"
    override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = file(u).let { f -> MatrixCursor(arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)).apply { addRow(arrayOf(f.name, f.length())) } }
    override fun insert(u: Uri, v: ContentValues?) = null
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0
    override fun delete(u: Uri, s: String?, a: Array<String>?) = 0

    companion object {
        fun uri(f: File): Uri { val root = f.path.substringAfter("dev.tenshell/"); return Uri.Builder().scheme("content").authority("dev.tenshell.files").path("/$root").build() }
    }
}
