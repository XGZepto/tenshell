package dev.tenshell.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Surface
import kotlin.math.max
import kotlin.math.min

/** One camera of the phone: preview, focus, light, zoom and pictures. Callbacks come on the main thread, except [Events.shot]. */
internal class Lens(context: Context, private val on: Events) {
    interface Events {
        /** The first picture of a new preview is on the screen. */
        fun ready()
        fun focused(ok: Boolean)
        fun failed()
        /** A finished JPEG, on a background thread. */
        fun shot(jpeg: ByteArray)
    }

    private val cameras = context.getSystemService(CameraManager::class.java)
    private val main = Handler(Looper.getMainLooper()); private val exec = context.mainExecutor
    private val side = HandlerThread("pictures").apply { start() }; private val work = Handler(side.looper)
    private fun id(front: Boolean) = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK }

    var front = false; private set
    private var facts: CameraCharacteristics? = null
    private var device: CameraDevice? = null; private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null; private var view: Surface? = null; private var film: Surface? = null
    /** Counts openings, so that late callbacks of a closed camera are ignored. */
    private var turn = 0

    val lit get() = facts?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
    val scenes get() = facts?.get(CameraCharacteristics.CONTROL_AVAILABLE_SCENE_MODES)?.toSet() ?: emptySet()
    private val active get() = facts?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: Rect(0, 0, 4000, 3000)
    private val mount get() = facts?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
    val zooms get() = facts?.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.let { it.lower..it.upper } ?: 1f..1f

    // ---- Settings of the next pictures
    var flash = CaptureRequest.CONTROL_AE_MODE_ON
    var torch = false
    var scene = 0
    var steady = false
    /** Where pictures are taken, if they should say so. */
    var place: android.location.Location? = null
    var zoom = 1f; private set
    private var spot: Array<MeteringRectangle>? = null; private var held = false; private var metering = false

    @SuppressLint("MissingPermission")
    fun open(front: Boolean, made: () -> Unit) {
        close(); this.front = front; zoom = 1f; spot = null; held = false
        val mine = ++turn
        try {
            val id = id(front) ?: id(!front) ?: return on.failed()
            facts = cameras.getCameraCharacteristics(id)
            cameras.openCamera(id, exec, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { if (mine != turn) d.close() else { device = d; made() } }
                override fun onDisconnected(d: CameraDevice) { d.close(); if (mine == turn) { device = null; on.failed() } }
                override fun onError(d: CameraDevice, why: Int) { Log.w(TAG, "camera error $why"); d.close(); if (mine == turn) { device = null; on.failed() } }
            })
        } catch (e: Exception) { Log.w(TAG, "camera: $e"); on.failed() }
    }

    fun close() {
        turn++; session = null; device?.close(); device = null; reader?.close(); reader = null; film = null; main.removeCallbacksAndMessages(null)
    }
    fun end() { close(); side.quitSafely() }

    /** The largest JPEG of [wide] to [high] that the sensor really has, without enlarged sizes. */
    private fun best(most: Int): Size {
        val a = active
        val all = facts?.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.JPEG).orEmpty()
        return all.filter { it.width <= min(a.width(), most) && it.height <= a.height() }.maxByOrNull { it.width.toLong() * it.height } ?: all.first()
    }

    /** Starts a preview on [view], and for a video also sends the picture to [film]. */
    fun start(view: Surface, film: Surface? = null, started: () -> Unit = {}) {
        val d = device ?: return
        session = null; this.view = view; this.film = film; spot = null; held = false
        reader?.close()
        val size = if (film != null) Size(1920, 1080) else best(Int.MAX_VALUE)
        reader = ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2).apply {
            setOnImageAvailableListener({ r -> r.acquireNextImage()?.use { i -> val b = i.planes[0].buffer; on.shot(ByteArray(b.remaining()).also(b::get)) } }, work)
        }
        val mine = turn
        try {
            d.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR, listOfNotNull(view, reader!!.surface, film).map(::OutputConfiguration), exec, object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) { if (mine != turn || this@Lens.view !== view) return; session = s; fresh = true; run(); started() }
                override fun onConfigureFailed(s: CameraCaptureSession) { if (mine == turn) on.failed() }
            }))
        } catch (e: Exception) { Log.w(TAG, "preview: $e"); on.failed() }
    }

    private fun CaptureRequest.Builder.common(): CaptureRequest.Builder {
        val dark = scene != 0 && film == null
        set(CaptureRequest.CONTROL_MODE, if (dark) CaptureRequest.CONTROL_MODE_USE_SCENE_MODE else CaptureRequest.CONTROL_MODE_AUTO)
        if (dark) set(CaptureRequest.CONTROL_SCENE_MODE, scene)
        set(CaptureRequest.CONTROL_AF_MODE, if (spot != null || held) CaptureRequest.CONTROL_AF_MODE_AUTO else if (film != null) CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO else CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
        spot?.let { set(CaptureRequest.CONTROL_AF_REGIONS, it); set(CaptureRequest.CONTROL_AE_REGIONS, it) }
        set(CaptureRequest.CONTROL_AE_LOCK, held && !metering)
        if (film != null) {
            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            set(CaptureRequest.FLASH_MODE, if (torch && lit) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
            set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, if (steady) CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON else CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
            facts?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.firstOrNull { it.lower == 30 && it.upper == 30 }?.let { set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        } else set(CaptureRequest.CONTROL_AE_MODE, if (metering) CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH else if (lit) flash else CaptureRequest.CONTROL_AE_MODE_ON)
        set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
        return this
    }
    private fun look() = device!!.createCaptureRequest(if (film != null) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(view!!); film?.let(::addTarget) }.common()

    private inline fun safely(what: String, act: () -> Unit) { try { act() } catch (e: Exception) { Log.w(TAG, "$what: $e") } }
    /** Applies changed settings to the preview. */
    fun run() = safely("run") { session?.setRepeatingRequest(look().build(), watch, main) }

    private var fresh = false; private var focus = 0; private var light = 0
    /** Waits for the camera to report something. Returns true when it is done. */
    private var wait: ((CaptureResult) -> Boolean)? = null
    private val watch = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) {
            if (s !== session) return
            focus = r.get(CaptureResult.CONTROL_AF_STATE) ?: 0; light = r.get(CaptureResult.CONTROL_AE_STATE) ?: 0
            if (fresh) { fresh = false; on.ready() }
            wait?.let { if (it(r)) { if (wait === it) wait = null } }
        }
    }
    private fun until(ms: Long, done: (CaptureResult?) -> Unit, test: (CaptureResult) -> Boolean) {
        val s = session; var over = false
        val late = Runnable { if (!over && s === session) { over = true; wait = null; done(null) } }
        main.postDelayed(late, ms)
        wait = { r -> if (over) true else if (test(r)) { over = true; main.removeCallbacks(late); wait = null; done(r); true } else false }
    }

    fun zoom(to: Float) { val z = to.coerceIn(zooms.start, zooms.endInclusive); if (z != zoom) { zoom = z; run() } }

    // ---- Focus

    /** Focuses on a point of the upright preview, each from 0 to 1. With [lock] the light stays as it is too. */
    fun focus(x: Float, y: Float, lock: Boolean) {
        val a = active; val w = a.width(); val h = a.height(); val r = h / 10
        val cx = (if (front) 1 - y else y) * w; val cy = (1 - x) * h
        spot = arrayOf(MeteringRectangle((cx - r).toInt().coerceIn(0, w - 2 * r), (cy - r).toInt().coerceIn(0, h - 2 * r), 2 * r, 2 * r, MeteringRectangle.METERING_WEIGHT_MAX - 1))
        held = false; seek(lock)
    }
    /** Focuses on the middle and keeps it, while the shutter key is down. */
    fun hold() { seek(true) }
    private fun seek(lock: Boolean) = safely("focus") {
        val s = session ?: return
        if (spot == null) held = true
        run(); s.capture(look().apply { set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL) }.build(), null, main)
        s.capture(look().apply { set(CaptureRequest.CONTROL_AE_LOCK, false); set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START) }.build(), null, main)
        var n = 0
        until(2500, { r -> if (lock) { held = true; run() }; on.focused(r?.get(CaptureResult.CONTROL_AF_STATE) == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED) }) {
            n++ > 2 && it.get(CaptureResult.CONTROL_AF_STATE).let { f -> f == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED || f == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED }
        }
    }
    /** Returns to focusing on whatever is in front. */
    fun free() { if (spot == null && !held) return; spot = null; held = false; safely("free") { session?.capture(look().apply { set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_CANCEL) }.build(), null, main) }; run() }

    // ---- Pictures

    /** Degrees to turn a picture when the phone is held at [tilt] degrees. */
    fun turn(tilt: Int) = (mount + (if (front) -tilt else tilt) + 720) % 360

    /** Takes a picture. [open] runs when the shutter opens. */
    fun shoot(tilt: Int, open: () -> Unit) {
        val s = session ?: return
        val burns = lit && film == null && (flash == CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH || flash == CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH && light == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED)
        when {
            // In the dark the camera focuses by the light of the metering flash, which takes up to two seconds.
            burns -> safely("light") {
                val was = held; val from = SystemClock.uptimeMillis(); var seen = false
                metering = true; held = true; run()
                s.capture(look().apply {
                    set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER_START)
                    if (!was) set(CaptureRequest.CONTROL_AF_TRIGGER, CaptureRequest.CONTROL_AF_TRIGGER_START)
                }.build(), null, main)
                until(1800, {
                    still(tilt, true, open); metering = false
                    main.postDelayed({ if (s === session && !was) free() }, 400)
                }) { r ->
                    val l = r.get(CaptureResult.CONTROL_AE_STATE); val f = r.get(CaptureResult.CONTROL_AF_STATE)
                    if (l == CaptureResult.CONTROL_AE_STATE_PRECAPTURE) seen = true
                    l != CaptureResult.CONTROL_AE_STATE_PRECAPTURE && (seen || SystemClock.uptimeMillis() - from > 700) && (f == CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED || f == CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED)
                }
            }
            focus == CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN -> until(600, { still(tilt, false, open) }) { it.get(CaptureResult.CONTROL_AF_STATE) != CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN }
            else -> still(tilt, false, open)
        }
    }

    private fun still(tilt: Int, burns: Boolean, open: () -> Unit) = safely("picture") {
        val d = device ?: return; val s = session ?: return; val r = reader ?: return
        val q = d.createCaptureRequest(if (film != null) CameraDevice.TEMPLATE_VIDEO_SNAPSHOT else CameraDevice.TEMPLATE_STILL_CAPTURE).apply { addTarget(r.surface); if (film != null) { addTarget(view!!); film?.let(::addTarget) } }.common()
        q.set(CaptureRequest.JPEG_ORIENTATION, turn(tilt)); q.set(CaptureRequest.JPEG_QUALITY, 95); place?.let { q.set(CaptureRequest.JPEG_GPS_LOCATION, it) }
        if (!burns && film == null) q.set(CaptureRequest.CONTROL_ENABLE_ZSL, true)
        s.capture(q.build(), object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureStarted(s: CameraCaptureSession, q: CaptureRequest, at: Long, n: Long) = open()
            override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, f: android.hardware.camera2.CaptureFailure) { Log.w(TAG, "no picture, reason ${f.reason}") }
        }, main)
    }

    internal companion object { const val TAG = "TenShell" }
}
