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
 * What the light uncovers: home or the app as it stood when the screen went off. The real one
 * comes in behind Android's own lock, which has its own face and its own way of leaving; none
 * of that is seen, as this lies over it until the real one stands.
 */
class Below(context: Context, private val status: Status) : View(context) {
    private var app: Bitmap? = null; private var bright = false; private var home = true; private var of = -1
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG); private val box = RectF()

    /** Which it is, and the app's picture: Android takes that as the screen goes off. */
    fun look() = AppLift.work.execute {
        try {
            val t = ActivityTaskManager.getInstance().getTasks(1).firstOrNull()
            val at = t == null || t.activityType == WindowConfiguration.ACTIVITY_TYPE_HOME || t.activityType == WindowConfiguration.ACTIVITY_TYPE_RECENTS
            // Android does not always have one ready: then it is asked to make one, or the last we had of it stands in.
            val shot = if (at) null else TaskSnapshotManager.getInstance().run { getTaskSnapshot(t.taskId, TaskSnapshotManager.RESOLUTION_ANY) ?: takeTaskSnapshot(t.taskId, false) }
            val b = shot?.wrapToBitmap(); val light = shot != null && shot.appearance and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS != 0
            Log.i(TAG, "below: ${t?.taskId} ${t?.topActivity?.shortClassName} home=$at picture=${b != null}")
            post { home = at; if (at || b != null || t?.taskId != of) { app = b; bright = light }; of = t?.taskId ?: -1; invalidate() }
        } catch (e: Exception) { Log.w(TAG, "below: $e") }
    }

    /** Nothing is known of what is to come: the ground alone is there. */
    val blank get() = app == null

    /** Home is drawn anew: it may have changed since. */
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
        /** Home is drawn for its picture, not for the screen: nothing moves on, and there is no frame to ask the time of. */
        private var posing = false
        /** The frame's time, for what moves as it draws. */
        fun frame() = if (posing) System.nanoTime() else android.view.Choreographer.getInstance().frameTimeNanos
        private val DARK = floatArrayOf(0f, 0f, 0f); private val LIGHT = floatArrayOf(1f, 1f, 1f)
    }
}
