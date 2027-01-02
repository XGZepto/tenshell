package dev.tenshell.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.location.LocationManager
import android.media.MediaActionSound
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.KeyEvent
import android.view.OrientationEventListener
import android.view.Surface
import android.view.TextureView
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.OnBackInvokedDispatcher
import dev.tenshell.kit.Tap
import dev.tenshell.ui.Look

/** The camera. Other apps can ask it for one picture or video, and it also opens over the lock screen. */
class CameraActivity : Activity(), TextureView.SurfaceTextureListener, Lens.Events {
    internal lateinit var wish: Wish; internal lateinit var lens: Lens; internal lateinit var deck: Deck; internal lateinit var choices: Choices
    private lateinit var view: TextureView
    private val side = HandlerThread("camera").apply { start() }; private val work by lazy { Handler(side.looper) }
    private val sound by lazy { MediaActionSound() }

    /** True when another app waits for the result. */
    var card = false; private set
    /** True when that app wants a video. */
    var films = false; private set
    private var secure = false
    private var into: Uri? = null
    private val locked get() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        Look.load(this); window.setDecorFitsSystemWindows(false); window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        wish = Wish(this); lens = Lens(this, this); view = TextureView(this); deck = Deck(this); choices = Choices(this, this).apply { visibility = android.view.View.GONE }
        view.surfaceTextureListener = this
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(0xFF262626.toInt())
            addView(view, FrameLayout.LayoutParams(720, 960).apply { topMargin = -120; bottomMargin = -120 }); addView(deck, 720, 720); addView(choices, 720, 720)
        })
        window.insetsController?.run { hide(WindowInsets.Type.statusBars()); systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY) { back() }
        asked(intent); deck.place(square(), true); deck.requestFocus()
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); intent = i; asked(i) }
    private fun asked(i: Intent) {
        secure = i.action == MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE || i.action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE
        setShowWhenLocked(secure); if (secure) { mine.clear(); lastAt = null; last = null; lastBig = null }
        films = i.action == MediaStore.ACTION_VIDEO_CAPTURE; card = films || i.action == MediaStore.ACTION_IMAGE_CAPTURE || i.action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE
        into = if (card) i.getParcelableExtra(MediaStore.EXTRA_OUTPUT, Uri::class.java) else null
        into?.let { if (!theirs(it)) { Log.w(Lens.TAG, "camera: the asking app may not write there"); into = null; setResult(RESULT_CANCELED); finish() } }
    }
    /** An app may only ask us to write where it can write itself. */
    private fun theirs(u: Uri) = u.scheme == "content" && (launchedFromUid == android.os.Process.myUid() ||
        try { initialCaller.checkContentUriPermission(u, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED } catch (e: RuntimeException) { false })

    // ---- Start and stop

    private var front = false; private var shown = false
    override fun onResume() {
        super.onResume(); shown = true; deck.dark()
        val need = listOfNotNull(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO.takeIf { films }).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1) else if (view.isAvailable && review == null) begin()
        tilts.enable(); newest(); if (wish.on(Wish.PLACE)) where()
    }
    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, got: IntArray) { if (names.isNotEmpty() && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) finish() }
    override fun onPause() { shown = false; cancel(); if (filming) stop(); letGo(); work.removeCallbacks(scan); lens.close(); tilts.disable(); super.onPause() }
    override fun onStop() { super.onStop(); offer = null; if (choices.up) choices.close() }
    override fun onDestroy() { lens.end(); side.quitSafely(); super.onDestroy() }

    private fun begin() = lens.open(front) { preview() }
    private fun surface(film: Boolean): Surface { view.surfaceTexture!!.setDefaultBufferSize(if (film) 1280 else 960, 720); return Surface(view.surfaceTexture) }
    private fun preview() { if (!view.isAvailable) return; lens.flash = wish.flash; lens.scene = wish.scene; lens.torch = false; lens.start(surface(false)) }
    override fun onSurfaceTextureAvailable(t: SurfaceTexture, w: Int, h: Int) { if (shown && checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) begin() }
    override fun onSurfaceTextureSizeChanged(t: SurfaceTexture, w: Int, h: Int) {}
    override fun onSurfaceTextureDestroyed(t: SurfaceTexture) = true
    override fun onSurfaceTextureUpdated(t: SurfaceTexture) {}

    /** Where the picture sits on the screen: square pictures fill it. */
    private fun square() = if (films || filming) tall(405f) else wish.ratio.let { (l, s) -> if (l == s) RectF(0f, 0f, 720f, 720f) else tall(720f * s / l) }
    private fun tall(w: Float) = RectF(360f - w / 2, 0f, 360f + w / 2, 720f)
    /** Fits the camera's picture to the visible part. */
    internal fun shape(r: RectF) {
        val wide = if (filming) 9f / 16 else 3f / 4; val high = maxOf(r.height(), r.width() / wide); val k = high / 960f
        view.setTransform(Matrix().apply { setScale(high * wide / 720f, k, 360f, 480f) })
        view.clipBounds = Rect(r.left.toInt(), (r.top + 120).toInt(), r.right.toInt(), (r.bottom + 120).toInt())
    }

    override fun ready() { deck.place(square(), true); deck.light(); work.removeCallbacks(scan); work.postDelayed(scan, 600) }
    override fun failed() { if (shown && !isFinishing) view.postDelayed({ if (shown && review == null && !filming) begin() }, 1000) }
    override fun focused(ok: Boolean) = deck.sharp(ok)

    private fun still(): Bitmap? = if (view.isAvailable) view.getBitmap(720, 960)?.let { val r = deck.window; Bitmap.createBitmap(it, r.left.toInt(), (r.top + 120).toInt().coerceAtLeast(0), r.width().toInt(), r.height().toInt().coerceAtMost(960)) } else null

    // ---- Settings

    /** Sets an option. [show]: the change is named on the screen for a moment. */
    internal fun choose(o: Option, n: Int, show: Boolean = true) {
        if (wish[o] == n) return
        if (show && o !== Wish.SIZE && o !== Wish.GRID) deck.cover(still(), if (o.icons[n][0].isLowerCase()) o.icons[n] else "HDR", if (o === Wish.MODE) o.values[n] else "${o.name} ${o.values[n]}")
        wish[o] = n; lens.flash = wish.flash; lens.scene = wish.scene
        if (o === Wish.PLACE && n != 0) where()
        lens.run()
        if (show && o !== Wish.SIZE && o !== Wish.GRID) deck.postDelayed({ deck.light(); deck.place(square(), false) }, 450) else deck.place(square(), false)
        deck.invalidate()
    }
    fun turn() { if (filming) return; deck.cover(still(), "camera-rotate", "Switch Camera"); deck.unaim(); front = !front; begin() }

    private var tilt = 0
    private val tilts by lazy { object : OrientationEventListener(this) { override fun onOrientationChanged(d: Int) { if (d == ORIENTATION_UNKNOWN) return; val off = Math.floorMod(d - tilt + 180, 360) - 180; if (kotlin.math.abs(off) > 55) tilt = (d + 45) / 90 * 90 % 360 } } }

    @SuppressLint("MissingPermission")
    private fun where() { lens.place = null; try { val m = getSystemService(LocationManager::class.java); m.getCurrentLocation(LocationManager.FUSED_PROVIDER, null, mainExecutor) { lens.place = it ?: m.getLastKnownLocation(LocationManager.FUSED_PROVIDER) } } catch (e: RuntimeException) { Log.w(Lens.TAG, "place: $e") } }

    // ---- Pictures

    /** The time when the timer ends. */
    var until = 0L; private set
    val counting get() = until != 0L
    private val fires = Runnable { until = 0L; deck.fade(true); now() }
    fun cancel() { if (!counting) return; until = 0L; view.removeCallbacks(fires); deck.fade(true); deck.invalidate() }

    fun shoot() {
        if (bursts) { letGo(); return }
        if (wish.wait > 0 && !filming) { until = SystemClock.uptimeMillis() + wish.wait * 1000; view.postDelayed(fires, wish.wait * 1000L); deck.invalidate() } else now()
    }
    private var busy = 0L
    private fun now() {
        // A picture that never arrives must not block the next one for long.
        if (SystemClock.uptimeMillis() - busy < 4000) return
        busy = SystemClock.uptimeMillis()
        val shape = if (filming) 16 to 9 else wish.ratio; shapes.addLast(shape)
        lens.shoot(tilt) { deck.shutter(); if (!filming && !wish.on(Wish.SOUND) && loud) sound.play(MediaActionSound.SHUTTER_CLICK) }
    }
    private val loud get() = getSystemService(android.media.AudioManager::class.java).ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL
    private val shapes = java.util.concurrent.ConcurrentLinkedDeque<Pair<Int, Int>>()

    private var bursts = false
    /** The shutter is held: focuses, or takes pictures until it is let go. */
    fun hold() { if (filming || counting || review != null) return; if (wish.on(Wish.MODE) && !card) { bursts = true; now() } else { deck.aim(360f, 360f, true); lens.hold(); holds = true } }
    private var holds = false
    /** The held shutter is let go without a picture. */
    fun letGo() { bursts = false; if (holds) { holds = false; lens.free(); deck.unaim() } }
    fun focus(x: Float, y: Float, lock: Boolean) {
        val wide = if (filming) 9f / 16 else 3f / 4; val r = deck.window; val high = maxOf(r.height(), r.width() / wide); val w = high * wide
        deck.aim(x, y, lock); lens.focus(((x - 360f) / w + .5f).coerceIn(0f, 1f), ((y - 360f) / high + .5f).coerceIn(0f, 1f), lock)
    }

    override fun shot(jpeg: ByteArray) {
        val (l, s) = shapes.pollFirst() ?: wish.ratio
        Log.i(Lens.TAG, "picture after ${SystemClock.uptimeMillis() - busy} ms")
        runOnUiThread { busy = 0L; if (bursts) now() else if (holds) letGo() }
        work.post {
            try {
                val cut = if (filming) jpeg else Keep.cut(jpeg, l, s)
                // A cut picture has lost its orientation, which the small copy needs.
                if (card) { val b = Keep.small(cut, 720, Keep.turned(jpeg)); runOnUiThread { kept = cut to jpeg; review = b; lens.close(); deck.fade(true) } }
                else { val u = Keep.picture(this, cut, jpeg); val b = Keep.small(cut, 192, Keep.turned(jpeg)); runOnUiThread { mine += u; show(u, b, false) } }
            } catch (e: Exception) { Log.w(Lens.TAG, "picture: $e"); runOnUiThread { android.widget.Toast.makeText(this, "The picture could not be saved.", android.widget.Toast.LENGTH_LONG).show() } }
        }
    }

    // ---- The last picture

    var last: Bitmap? = null; private set
    var lastFilm = false; private set
    var lastBig: Bitmap? = null; private set
    private var lastAt: Uri? = null
    /** Pictures taken since the camera was opened. Over the lock screen only these are shown. */
    private val mine = ArrayList<Uri>()
    private fun show(u: Uri, b: Bitmap?, film: Boolean) { lastAt = u; last = b; lastFilm = film; lastBig = null; deck.thumb() }
    private fun newest() { if (card) return; val shut = locked; work.post {
        val (u, b) = (if (shut) mine.lastOrNull()?.let { it to Keep.thumb(this, it) } else Keep.last(this)) ?: (null to null)
        runOnUiThread { if (u != lastAt || b == null) { lastAt = u; last = b; lastBig = null; lastFilm = u?.path?.contains("video") == true; deck.invalidate() } }
    } }
    fun big() { val u = lastAt ?: return; if (lastBig != null) return; work.post { val b = try { contentResolver.loadThumbnail(u, android.util.Size(720, 720), null) } catch (e: java.io.IOException) { null }; runOnUiThread { if (u == lastAt) { lastBig = b; deck.invalidate() } } } }
    /** Runs once the phone is unlocked. */
    private fun open(act: () -> Unit) { if (!locked) act() else getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() { override fun onDismissSucceeded() = act() }) }
    private fun kind(u: Uri) = if (u.path?.contains("video") == true) "video/mp4" else "image/jpeg"
    private fun go(i: Intent) = try { startActivity(i) } catch (e: RuntimeException) { Log.w(Lens.TAG, "open: $e") }
    fun pictures() { val u = lastAt ?: return; open { go(Intent("com.android.camera.action.REVIEW").setDataAndType(u, kind(u)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).takeIf { it.resolveActivity(packageManager) != null } ?: Intent(Intent.ACTION_VIEW).setDataAndType(u, kind(u)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } }
    fun share() { val u = lastAt ?: return; open { go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(kind(u)).putExtra(Intent.EXTRA_STREAM, u).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null)) } }
    fun discard() {
        val u = lastAt ?: return
        try { Keep.drop(this, u); mine -= u; lastAt = null; last = null; newest() }
        // Pictures of other apps need the user's yes.
        catch (e: SecurityException) { try { startIntentSenderForResult(MediaStore.createDeleteRequest(contentResolver, listOf(u)).intentSender, 2, null, 0, 0, 0) } catch (e: Exception) { Log.w(Lens.TAG, "delete: $e") } }
    }

    // ---- For another app

    var review: Bitmap? = null; private set
    private var kept: Pair<ByteArray, ByteArray>? = null; private var keptFilm: Uri? = null
    fun again() { keptFilm?.let { if (into == null) Keep.drop(this, it) }; keptFilm = null; kept = null; review = null; deck.dark(); begin() }
    fun accept() {
        val film = keptFilm
        if (film != null) { setResult(RESULT_OK, Intent().setData(film).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); finish(); return }
        val (cut, whole) = kept ?: return; kept = null; val u = into
        work.post {
            val ok = try { if (u != null) Keep.write(this, u, cut, whole); true } catch (e: Exception) { Log.w(Lens.TAG, "hand over: $e"); false }
            val small = if (u == null) Keep.small(cut, 160, Keep.turned(whole)) else null
            runOnUiThread { setResult(if (ok) RESULT_OK else RESULT_CANCELED, small?.let { Intent("inline-data").putExtra("data", it) }); finish() }
        }
    }
    fun leave() { setResult(RESULT_CANCELED); finish() }

    // ---- Video

    var filming = false; private set
    private var tape: MediaRecorder? = null; private var reel: Pair<Uri, ParcelFileDescriptor>? = null; private var began = 0L
    val long get() = if (began == 0L) 0L else (SystemClock.elapsedRealtime() - began) / 1000

    fun film() {
        if (filming || tape != null) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2); return }
        letGo(); deck.unaim(); offer = null; deck.cover(still(), "", "")
        try {
            val out = into?.let { it to contentResolver.openFileDescriptor(it, "rw")!! } ?: Keep.video(this); reel = out
            val s = wish.film; val small = films && intent.getIntExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1) == 0
            val w = if (small) 640 else s.width; val h = if (small) 480 else s.height
            val r = MediaRecorder(this); tape = r
            r.setAudioSource(MediaRecorder.AudioSource.CAMCORDER); r.setVideoSource(MediaRecorder.VideoSource.SURFACE); r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setVideoEncoder(MediaRecorder.VideoEncoder.H264); r.setVideoSize(w, h); r.setVideoFrameRate(30); r.setVideoEncodingBitRate(if (h > 1000) 17_000_000 else if (h > 500) 10_000_000 else 2_000_000)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setAudioSamplingRate(48000); r.setAudioChannels(2); r.setAudioEncodingBitRate(128_000)
            r.setOrientationHint(lens.turn(tilt)); r.setOutputFile(out.second.fileDescriptor)
            lens.place?.let { r.setLocation(it.latitude.toFloat(), it.longitude.toFloat()) }
            if (films) { intent.getIntExtra(MediaStore.EXTRA_DURATION_LIMIT, 0).let { if (it > 0) r.setMaxDuration(it * 1000) }; intent.getLongExtra(MediaStore.EXTRA_SIZE_LIMIT, 0).let { if (it > 0) r.setMaxFileSize(it) } }
            r.setOnInfoListener { _, what, _ -> if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED || what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED) stop() }
            r.setOnErrorListener { _, what, _ -> Log.w(Lens.TAG, "recorder error $what"); stop() }
            r.prepare(); filming = true; began = 0L; lens.steady = wish.on(Wish.STEADY)
            lens.start(surface(true), r.surface) { try { if (!wish.on(Wish.SOUND) && loud) sound.play(MediaActionSound.START_VIDEO_RECORDING); r.start(); began = SystemClock.elapsedRealtime(); deck.invalidate() } catch (e: RuntimeException) { Log.w(Lens.TAG, "record: $e"); stop() } }
        } catch (e: Exception) { Log.w(Lens.TAG, "film: $e"); stop() }
    }
    fun stop() {
        val r = tape ?: return; val out = reel; tape = null; reel = null
        val ran = began != 0L && try { r.stop(); true } catch (e: RuntimeException) { false }
        r.release(); filming = false; began = 0L; try { out?.second?.close() } catch (e: java.io.IOException) {}
        if (out != null) if (ran) {
            if (!wish.on(Wish.SOUND) && loud) sound.play(MediaActionSound.STOP_VIDEO_RECORDING)
            if (out.first != into) Keep.show(this, out.first)
            val b = poster(out.first)
            if (card) { keptFilm = out.first; review = b ?: Bitmap.createBitmap(720, 405, Bitmap.Config.ARGB_8888); lens.close(); deck.light(); return }
            mine += out.first; show(out.first, b, true)
        } else if (out.first != into) Keep.drop(this, out.first)
        if (shown) { deck.cover(null, "", ""); preview() }
    }
    private fun poster(u: Uri): Bitmap? = try { android.media.MediaMetadataRetriever().use { it.setDataSource(this, u); it.getScaledFrameAtTime(0, 0, 720, 720) } } catch (e: RuntimeException) { null }

    // ---- Codes

    internal var offer: Codes.Offer? = null; private set
    private var code: String? = null; private var skipped: String? = null; private var missed = 0
    private val scan: Runnable = object : Runnable { override fun run() {
        if (!shown || card || filming || counting || review != null || wish.on(Wish.CODES) || choices.up) { if (shown) work.postDelayed(this, 1000); return }
        val b = Bitmap.createBitmap(540, 720, Bitmap.Config.ARGB_8888); val sync = java.util.concurrent.CountDownLatch(1)
        runOnUiThread { if (view.isAvailable) view.getBitmap(b); sync.countDown() }; sync.await()
        val t = Codes.read(b); b.recycle()
        runOnUiThread { found(t) }
        work.postDelayed(this, 350)
    } }
    private fun found(t: String?) {
        if (t == null) { if (++missed > 8) { skipped = null; if (offer != null) { offer = null; code = null; deck.invalidate() } }; return }
        missed = 0; if (t == code && offer != null || t == skipped || !shown || choices.up) return
        code = t; offer = Codes.offer(t); deck.invalidate()
    }
    fun skip() { skipped = code; offer = null; deck.invalidate() }
    fun take() {
        val o = offer ?: return; val t = code.orEmpty(); skip()
        if (o.open == null) { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Code", t)); return }
        open { go(o.open) }
    }

    // ---- Keys

    private fun back() { when { choices.up -> choices.back(); counting -> cancel(); filming -> stop(); review != null -> again(); offer != null -> skip(); card -> leave(); else -> { if (secure) finish() else moveTaskToBack(true) } } }

    private val tap = Tap()
    /** The shutter is shown pressed while its key is down. */
    var pushed = false; private set
    private var took = false
    private val held = Runnable { if (pushed) hold() }
    private fun isShutter(code: Int) = code == KeyEvent.KEYCODE_SPACE || code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_CAMERA || code == KeyEvent.KEYCODE_HEADSETHOOK || code == KeyEvent.KEYCODE_VOLUME_MUTE || code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (e.keyCode == KeyEvent.KEYCODE_MENU) return tap.of(e) { if (counting) cancel() else if (choices.up) choices.close() else if (!filming && review == null) choices.open() }
        val click = e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.keyCode == KeyEvent.KEYCODE_ENTER
        if (!choices.up && (isShutter(e.keyCode) || click && (pushed || deck.picked == Deck.Key.MAIN))) { shutter(e); return true }
        if (e.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(e)
        if (choices.up && e.keyCode != KeyEvent.KEYCODE_BACK) { if (choices.key(e.keyCode, e)) return true }
        else if (click) { if (e.repeatCount == 0) deck.press(deck.picked); return true }
        else if (deck.key(e.keyCode)) return true
        else if (e.repeatCount == 0 && letter(e)) return true
        return super.dispatchKeyEvent(e)
    }
    private fun shutter(e: KeyEvent) {
        if (e.action == KeyEvent.ACTION_DOWN) {
            if (e.repeatCount != 0) return
            if (counting) { cancel(); took = true; return }
            pushed = true; took = false; view.postDelayed(held, 300); deck.invalidate()
        } else {
            view.removeCallbacks(held); val was = pushed; pushed = false; deck.invalidate()
            if (was && !took && !e.isCanceled) deck.press(Deck.Key.MAIN) else letGo()
        }
    }
    private fun letter(e: KeyEvent): Boolean {
        if (filming || counting || review != null) return false
        when (e.keyCode) {
            KeyEvent.KEYCODE_S -> turn()
            KeyEvent.KEYCODE_V -> if (!card) film() else return false
            KeyEvent.KEYCODE_P -> if (!card) pictures() else return false
            KeyEvent.KEYCODE_DEL -> return false
            else -> {
                val ch = e.unicodeChar.toChar().uppercase(); val o = listOf(Wish.FLASH, Wish.TIMER, Wish.SCENE, Wish.RATIO, Wish.HDR, Wish.GRID).firstOrNull { it.letter == ch } ?: return false
                if (films || o === Wish.FLASH && !lens.lit) return false
                choose(o, (wish[o] + 1) % o.values.size)
            }
        }
        return true
    }
}
