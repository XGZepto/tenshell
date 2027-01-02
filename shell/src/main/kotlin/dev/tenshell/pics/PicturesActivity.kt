package dev.tenshell.pics

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import dev.tenshell.kit.AppActivity
import dev.tenshell.kit.Page

/** The Pictures app. It is dark in both themes, as in BlackBerry 10. */
class PicturesActivity : AppActivity() {
    override fun attachBaseContext(c: Context) { super.attachBaseContext(c); applyOverrideConfiguration(Dark.it) }
    override fun first() = PicturesPage(this)
}

/** Shows a picture that another app opens, or lets that app choose pictures. */
class ShowActivity : AppActivity() {
    override fun attachBaseContext(c: Context) { super.attachBaseContext(c); applyOverrideConfiguration(Dark.it) }
    override fun onCreate(saved: Bundle?) { super.onCreate(saved); pages.out = { finish() } }
    override fun first(): Page {
        val i = intent; val type = i.resolveType(this)
        if (i.action == Intent.ACTION_PICK || i.action == Intent.ACTION_GET_CONTENT) {
            setResult(Activity.RESULT_CANCELED)
            val types = i.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList() ?: listOf(type ?: i.data?.toString().orEmpty())
            val films = if (types.all { "video" in it }) true else if (types.all { "image" in it }) false else null
            return PicturesPage(this, films, i.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false), ::give)
        }
        val u = i.data ?: return PicturesPage(this)
        // A picture from the phone's storage shows its album around it, as after taking one.
        val id = if (u.authority == MediaStore.AUTHORITY) u.lastPathSegment?.toLongOrNull() else null
        val one = Media.loose(this, u, type)
        return if (id == null) ViewPage(this, one) { listOf(one) } else ViewPage(this, one.copy(id = id)) { around(one.copy(id = id)) }
    }
    private var album: Long? = null
    private fun around(s: Shot): List<Shot> { if (album == null) album = Media.all.firstOrNull { it.id == s.id }?.albumId; return album?.let { a -> Media.all.filter { it.albumId == a } } ?: listOf(s) }
    private fun give(l: List<Uri>) {
        val r = Intent().setData(l[0]).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); if (l.size > 1) r.clipData = ClipData.newRawUri(null, l[0]).also { d -> l.drop(1).forEach { d.addItem(ClipData.Item(it)) } }
        setResult(Activity.RESULT_OK, r); finish()
    }
}

private object Dark { val it get() = Configuration().apply { fontScale = 0f; uiMode = Configuration.UI_MODE_NIGHT_YES } }
