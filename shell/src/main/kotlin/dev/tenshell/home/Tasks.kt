package dev.tenshell.home

import android.app.ActivityManager
import android.app.ActivityOptions
import android.app.ActivityTaskManager
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.window.TaskSnapshotManager
import dev.tenshell.system.TAG

class Frame(val taskId: Int, val name: String, val packageName: String, var picture: Bitmap?)

/** The apps that are open, newest first, as Android keeps them. */
class Tasks(private val context: Context) {
    fun load(known: List<Frame>): List<Frame> = try {
        ActivityTaskManager.getInstance().getRecentTasks(8, ActivityManager.RECENT_IGNORE_UNAVAILABLE, context.userId)
            .filter { it.baseIntent?.component?.packageName != context.packageName && it.numActivities > 0 }
            .mapNotNull { t ->
                val pkg = (t.topActivity ?: t.baseIntent.component)?.packageName ?: return@mapNotNull null
                val name = try { context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)) }.toString() } catch (e: Exception) { pkg }
                Frame(t.taskId, name, pkg, known.firstOrNull { it.taskId == t.taskId }?.picture ?: picture(t.taskId))
            }
    } catch (e: Exception) { Log.w(TAG, "open apps", e); emptyList() }

    private fun picture(id: Int): Bitmap? = try {
        TaskSnapshotManager.getInstance().getTaskSnapshot(id, TaskSnapshotManager.RESOLUTION_ANY)?.wrapToBitmap()
    } catch (e: Exception) { null }

    fun open(id: Int) = try {
        ActivityTaskManager.getService().startActivityFromRecents(id, ActivityOptions.makeBasic().toBundle()); true
    } catch (e: Exception) { Log.w(TAG, "open $id", e); false }

    fun close(id: Int) = try { ActivityTaskManager.getInstance().removeTask(id) } catch (e: Exception) { false }
}
