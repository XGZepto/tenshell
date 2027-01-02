package dev.tenshell.camera

import android.content.Context
import android.hardware.camera2.CaptureRequest

/** A camera setting with its values. The first value is the normal one. [icons] go with the values. */
internal class Option(val key: String, val name: String, val values: List<String>, val icons: List<String>, val letter: String? = null)

/** The camera settings, which stay as they are until changed. */
internal class Wish(c: Context) {
    private val kept = c.getSharedPreferences("camera", Context.MODE_PRIVATE)
    operator fun get(o: Option) = kept.getInt(o.key, 0).coerceIn(o.values.indices)
    operator fun set(o: Option, n: Int) {
        kept.edit().apply {
            putInt(o.key, n)
            // HDR is a scene of its own in the camera, so only one of the two can be on.
            if (n != 0 && o === HDR) putInt(SCENE.key, 0)
            if (n != 0 && o === SCENE) putInt(HDR.key, 0)
        }.apply()
    }
    fun on(o: Option) = this[o] != 0

    /** A burst is too fast for the flash. */
    val flash get() = if (on(MODE)) CaptureRequest.CONTROL_AE_MODE_ON else when (this[FLASH]) { 0 -> CaptureRequest.CONTROL_AE_MODE_ON_AUTO_FLASH; 1 -> CaptureRequest.CONTROL_AE_MODE_ON; else -> CaptureRequest.CONTROL_AE_MODE_ON_ALWAYS_FLASH }
    val wait get() = intArrayOf(0, 3, 10)[this[TIMER]]
    val scene get() = if (on(HDR)) CaptureRequest.CONTROL_SCENE_MODE_HDR else intArrayOf(0, CaptureRequest.CONTROL_SCENE_MODE_ACTION, CaptureRequest.CONTROL_SCENE_MODE_BEACH, CaptureRequest.CONTROL_SCENE_MODE_NIGHT)[this[SCENE]]
    /** The long and the short side of the picture. */
    val ratio get() = listOf(1 to 1, 4 to 3, 16 to 9)[this[RATIO]]
    val film get() = if (this[SIZE] == 0) android.util.Size(1920, 1080) else android.util.Size(1280, 720)

    companion object {
        val FLASH = Option("flash", "Flash", listOf("Auto", "Off", "On"), listOf("lightning-a", "lightning-slash", "lightning-fill"), "F")
        val TIMER = Option("timer", "Timer", listOf("Off", "3 Seconds", "10 Seconds"), listOf("timer", "3", "10"), "T")
        val SCENE = Option("scene", "Scene", listOf("Auto", "Action", "Beach or Snow", "Night"), listOf("mountains", "person-simple-run", "snowflake", "moon"), "N")
        val RATIO = Option("ratio", "Aspect Ratio", listOf("1:1", "4:3", "16:9"), listOf("1:1", "4:3", "16:9"), "R")
        val HDR = Option("hdr", "HDR", listOf("Off", "On"), listOf("HDR", "HDR"), "H")
        val MODE = Option("mode", "Mode", listOf("Normal", "Burst"), listOf("camera", "images"))
        val GRID = Option("grid", "Grid Lines", listOf("Off", "On"), listOf("grid-nine", "grid-nine"), "G")
        val PLACE = Option("place", "Geotag Pictures", listOf("Off", "On"), listOf("map-pin", "map-pin"))
        val SIZE = Option("size", "Video Size", listOf("1080p", "720p"), listOf("film-strip", "film-strip"))
        val STEADY = Option("steady", "Video Stabilization", listOf("Off", "On"), listOf("hand", "hand"))
        val SOUND = Option("sound", "Shutter Sound", listOf("On", "Off"), listOf("speaker-high", "speaker-slash"))
        val CODES = Option("codes", "Scan Codes", listOf("On", "Off"), listOf("qr-code", "qr-code"))
    }
}
