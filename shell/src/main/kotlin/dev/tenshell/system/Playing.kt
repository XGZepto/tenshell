package dev.tenshell.system

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.tenshell.hub.Notices
import dev.tenshell.kit.Desk

/** What is playing, in whatever app, for the lock screen and the volume strip. */
class Playing(private val context: Context) {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    val heard = mutableListOf<() -> Unit>()
    var now: MediaController? = null; private set
    val on get() = now?.playbackState?.state.let { it == PlaybackState.STATE_PLAYING || it == PlaybackState.STATE_BUFFERING }
    val title get() = word(MediaMetadata.METADATA_KEY_TITLE) { it.title }
    val artist get() = word(MediaMetadata.METADATA_KEY_ARTIST) { it.subtitle }
    val cover: Bitmap? get() = now?.metadata?.let { m -> KEYS.firstNotNullOfOrNull(m::getBitmap) ?: PLACES.firstNotNullOfOrNull(m::getString)?.let(::fetch) }
    // Some players give only where the picture is.
    private var at: String? = null; private var got: Bitmap? = null
    private fun fetch(place: String): Bitmap? {
        if (place != at) {
            at = place; got = null
            if (place.startsWith("content:")) Desk.work.execute {
                val b = try { ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(place))) { d, i, _ -> val k = maxOf(1, minOf(i.size.width, i.size.height) / 208); d.setTargetSampleSize(k); d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE } } catch (e: Exception) { Log.i(TAG, "cover: $e"); null }
                main.post { if (at == place && b != null) { got = b; tell() } }
            }
        }
        return got
    }
    private inline fun word(key: String, other: (android.media.MediaDescription) -> CharSequence?) = now?.metadata?.let { it.getString(key) ?: it.description?.let(other) }?.toString() ?: ""

    // A player's session is there before it plays anything, so all of them are listened to.
    private var all = listOf<MediaController>()
    private val changes = MediaSessionManager.OnActiveSessionsChangedListener { l -> take(l.orEmpty()) }
    private val tune = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(s: PlaybackState?) = choose()
        override fun onMetadataChanged(m: MediaMetadata?) = choose()
        override fun onSessionDestroyed() = look()
    }
    private val self = ComponentName(context, Notices::class.java)

    init {
        try { sessions.addOnActiveSessionsChangedListener(changes, self, main) } catch (e: SecurityException) { Log.w(TAG, "playing: $e") }
        look()
    }
    fun close() { sessions.removeOnActiveSessionsChangedListener(changes); all.forEach { it.unregisterCallback(tune) }; all = emptyList(); now = null; heard.clear() }

    fun look() = take(try { sessions.getActiveSessions(self) } catch (e: SecurityException) { emptyList() })
    private fun take(l: List<MediaController>) { all.forEach { it.unregisterCallback(tune) }; all = l; l.forEach { it.registerCallback(tune, main) }; choose() }
    private fun choose() {
        fun of(vararg s: Int) = all.filter { it.metadata != null && it.playbackState?.state.let { x -> x != null && x in s } }
        val plays = of(PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING); val rests = of(PlaybackState.STATE_PAUSED)
        fun List<MediaController>.same() = firstOrNull { it.sessionToken == now?.sessionToken } ?: firstOrNull()
        now = plays.same() ?: rests.same(); tell()
    }
    private fun tell() = heard.toList().forEach { it() }

    fun back() = now?.transportControls?.skipToPrevious()
    fun next() = now?.transportControls?.skipToNext()
    fun turn() = now?.transportControls?.run { if (on) pause() else play() }

    private companion object {
        val KEYS = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val PLACES = listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
    }
}
