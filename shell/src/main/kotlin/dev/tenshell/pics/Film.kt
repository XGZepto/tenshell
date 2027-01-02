package dev.tenshell.pics

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout

/** Plays one video. [told] is called when something changes. */
class Film(private val context: Context, private val told: () -> Unit) {
    private val face = TextureView(context).apply { isOpaque = false }
    /** Fills the screen. The video keeps its shape in the middle of it. */
    val view = object : FrameLayout(context) {
        init { isClickable = false; addView(face) }
        override fun onTouchEvent(e: android.view.MotionEvent) = false
    }
    private var player: MediaPlayer? = null; private var surface: Surface? = null; private var ready = false; private var wants = false
    var w = 0; private set
    var h = 0; private set
    val on get() = player != null
    val plays get() = player != null && wants
    val long get() = if (ready) player!!.duration else 0
    val at get() = if (ready) player!!.currentPosition else 0

    init {
        face.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) { surface = Surface(t); player?.setSurface(surface) }
            override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {}
            override fun onSurfaceTextureDestroyed(t: SurfaceTexture): Boolean { player?.setSurface(null); surface?.release(); surface = null; return true }
            override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}
        }
    }

    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build()
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(sound).setOnAudioFocusChangeListener { if (it < 0 && it != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) pause() }.build()

    fun play(s: Shot) {
        stop(); wants = true; view.visibility = View.VISIBLE
        val p = MediaPlayer(); player = p
        try {
            p.setAudioAttributes(sound); p.setDataSource(context, s.uri); p.setSurface(surface)
            p.setOnVideoSizeChangedListener { _, a, b -> if (a > 0 && b > 0) { w = a; h = b; val k = minOf(720f / a, 720f / b); face.layoutParams = FrameLayout.LayoutParams((a * k).toInt(), (b * k).toInt(), android.view.Gravity.CENTER) } }
            p.setOnPreparedListener { ready = true; if (wants) go(); told() }
            p.setOnCompletionListener { wants = false; quiet(); told() }
            p.setOnErrorListener { _, what, more -> android.util.Log.w(dev.tenshell.system.TAG, "video $what $more"); stop(); told(); true }
            p.prepareAsync()
        } catch (e: Exception) { android.util.Log.w(dev.tenshell.system.TAG, "video", e); stop() }
        told()
    }
    private fun go() { audio.requestAudioFocus(focus); player!!.start(); view.keepScreenOn = true }
    private fun quiet() { audio.abandonAudioFocusRequest(focus); view.keepScreenOn = false }
    fun pause() { if (!plays) return; wants = false; if (ready) player!!.pause(); quiet(); told() }
    fun turn() { if (plays) pause() else if (player != null) { wants = true; if (ready) go(); told() } }
    fun seek(ms: Int) { if (ready) { player!!.seekTo(ms.toLong(), MediaPlayer.SEEK_CLOSEST); told() } }
    /** Shows a frame near [ms] while the finger moves along the line. */
    fun peek(ms: Int) { if (ready) player!!.seekTo(ms.toLong(), MediaPlayer.SEEK_CLOSEST_SYNC) }
    fun skip(ms: Int) = seek((at + ms).coerceIn(0, maxOf(0, long - 1)))
    fun stop() { val p = player ?: return; player = null; ready = false; wants = false; w = 0; h = 0; quiet(); p.release(); view.visibility = View.INVISIBLE }
}
