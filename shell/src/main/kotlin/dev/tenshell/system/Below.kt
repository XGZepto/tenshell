package dev.tenshell.system

import android.app.ActivityTaskManager
import android.app.WindowConfiguration
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Picture
import android.graphics.RectF
import android.util.Log
import android.view.View
import android.view.WindowInsetsController
import android.window.TaskSnapshotManager
import dev.tenshell.home.HomeActivity
import dev.tenshell.ui.Look

/**
 * A picture of home or of the last app, shown under the lock screen as it is swiped away. It hides
 * Android's unlock animation until the real screen is ready.
 */
class Below(context: Context, private val status: Status) : View(context) {
    private var app: Bitmap? = null; private var bright = false; private var home = true; private var of = -1
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG); private val box = RectF()

    /** Finds whether home or an app is in front, and gets the app's screenshot. */
    fun look() = AppLift.work.execute {
        try {
            val t = ActivityTaskManager.getInstance().getTasks(1).firstOrNull()
            val at = t == null || t.activityType == WindowConfiguration.ACTIVITY_TYPE_HOME || t.activityType == WindowConfiguration.ACTIVITY_TYPE_RECENTS
            // Take a new screenshot if Android has none. If that fails, the previous one for this app is kept.
            val shot = if (at) null else TaskSnapshotManager.getInstance().run { getTaskSnapshot(t.taskId, TaskSnapshotManager.RESOLUTION_ANY) ?: takeTaskSnapshot(t.taskId, false) }
            val b = shot?.wrapToBitmap(); val light = shot != null && shot.appearance and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS != 0
            Log.i(TAG, "below: ${t?.taskId} ${t?.topActivity?.shortClassName} home=$at picture=${b != null}")
            post { home = at; if (at || b != null || t?.taskId != of) { app = b; bright = light }; of = t?.taskId ?: -1; invalidate() }
        } catch (e: Exception) { Log.w(TAG, "below: $e") }
    }

    /** True when there is no picture, so only the wallpaper is drawn. */
    val blank get() = app == null

    /** Takes a fresh picture of home, or clears the picture if [plain]. */
    fun ready(plain: Boolean) {
        if (plain) { app = null; bright = false; invalidate(); return }
        if (!home) return
        val v = HomeActivity.view ?: return
        val root = v.rootView
        app = try {
            val p = Picture(); posing = true; try { root.draw(p.beginRecording(root.width, root.height)) } finally { posing = false }; p.endRecording()
            Bitmap.createBitmap(p, root.width, root.height, Bitmap.Config.HARDWARE).also { v.invalidate(); HomeActivity.hub?.invalidate() }
        } catch (e: Exception) { Log.w(TAG, "home's picture: $e"); null }
        bright = v.atHub && resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK != Configuration.UI_MODE_NIGHT_YES
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(Color.BLACK)
        (app ?: Look.wallpaper)?.let { box.set(0f, 0f, 720f, 720f); c.drawBitmap(it, null, box, paint) }
        Bar.draw(c, context, status, light = if (bright) DARK else LIGHT)
    }

    companion object {
        /** True while home is drawn into a picture, when no frame time is available. */
        private var posing = false
        /** The current frame time, for animations that run while drawing. */
        fun frame() = if (posing) System.nanoTime() else android.view.Choreographer.getInstance().frameTimeNanos
        private val DARK = floatArrayOf(0f, 0f, 0f); private val LIGHT = floatArrayOf(1f, 1f, 1f)
    }
}
