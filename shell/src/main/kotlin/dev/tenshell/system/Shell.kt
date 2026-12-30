package dev.tenshell.system

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import android.view.RemoteAnimationTarget

const val TAG = "TenShell"

private const val LAUNCHER_PROXY = "com.android.systemui.shared.recents.ILauncherProxy"
private const val RECENT_TASKS = "com.android.wm.shell.recents.IRecentTasks"
private const val RUNNER = "com.android.wm.shell.recents.IRecentsAnimationRunner"
private const val CONTROLLER = "com.android.wm.shell.recents.IRecentsAnimationController"

private const val FIRST = IBinder.FIRST_CALL_TRANSACTION

/** What SystemUI calls on us. Every call is oneway; the ones we have no use for are let pass. */
abstract class LauncherProxy : Binder() {
    init { attachInterface(null, LAUNCHER_PROXY) }

    abstract fun connected(recents: RecentTasks?, transitions: IBinder?)
    /** The lock is shown, lies under another window, or asks for the PIN. */
    abstract fun lock(showing: Boolean, covered: Boolean, pin: Boolean)
    /** Android's power menu has come up: the power or End key is held. */
    abstract fun powerMenu(shown: Boolean)
    abstract fun recentsKey()

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code !in FIRST..LAST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(LAUNCHER_PROXY)
        when (code - FIRST) {
            6 -> recentsKey()
            12 -> {
                val params = data.readTypedObject(Bundle.CREATOR)
                connected(params?.getBinder(RECENT_TASKS)?.let(::RecentTasks), params?.getBinder("com.android.wm.shell.shared.IShellTransitions"))
            }
            16 -> { val f = data.readLong(); if (data.readInt() == 0) { powerMenu(f and (1L shl 15) != 0L); lock(f and (1L shl 6) != 0L || f and (1L shl 9) != 0L, f and (1L shl 9) != 0L, f and (1L shl 3) != 0L) } }
            // SystemUI waits for this answer before it binds again.
            35 -> data.readStrongBinder()?.let { answer(it) }
        }
        return true
    }

    private fun answer(callback: IBinder) {
        val out = Parcel.obtain()
        try {
            out.writeInterfaceToken("android.os.IRemoteCallback")
            out.writeTypedObject<Bundle>(null, 0)
            callback.transact(FIRST, out, null, FLAG_ONEWAY)
        } finally { out.recycle() }
    }
}

/** The window manager's hand-over of the app in front, as a surface we may move. */
class RecentTasks(private val binder: IBinder) {
    fun take(context: Context, home: Intent, eventTime: Long, runner: Runner) {
        val options = ActivityOptions.makeBasic().apply {
            pendingIntentBackgroundActivityStartMode = ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
            setTransientLaunch()
            setSourceInfo(ActivityOptions.SourceInfo.TYPE_RECENTS_ANIMATION, eventTime)
        }
        val pending = PendingIntent.getActivity(
            context, 0, Intent().setPackage(context.packageName),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_ALLOW_UNSAFE_IMPLICIT_INTENT or Intent.FILL_IN_COMPONENT,
        )
        val out = Parcel.obtain()
        try {
            out.writeInterfaceToken(RECENT_TASKS)
            out.writeTypedObject(pending, 0)
            out.writeTypedObject(home, 0)
            out.writeTypedObject(options.toBundle(), 0)
            out.writeTypedObject<Bundle>(null, 0) // no window container change
            out.writeStrongBinder(context.iApplicationThread.asBinder())
            out.writeStrongBinder(runner)
            binder.transact(FIRST + 5, out, null, IBinder.FLAG_ONEWAY)
        } finally { out.recycle() }
    }
}

abstract class Runner : Binder() {
    init { attachInterface(null, RUNNER) }

    abstract fun started(controller: Controller, apps: Array<RemoteAnimationTarget>)
    abstract fun canceled()

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code !in FIRST..LAST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags)
        data.enforceInterface(RUNNER)
        when (code - FIRST) {
            1 -> canceled()
            2 -> {
                val controller = Controller(data.readStrongBinder())
                started(controller, data.createTypedArray(RemoteAnimationTarget.CREATOR) ?: emptyArray())
            }
        }
        return true
    }
}

class Controller(private val binder: IBinder) {
    /** Blocks until the window manager has it: not for the main thread. */
    fun finish(toHome: Boolean) = call(1) {
        it.writeInt(if (toHome) 1 else 0)
        it.writeInt(if (toHome) 1 else 0) // the app hears it was left, as with the home key
        it.writeStrongBinder(null)
    }

    fun inputToHome(on: Boolean) = call(2) { it.writeInt(if (on) 1 else 0) }

    private inline fun call(method: Int, write: (Parcel) -> Unit) {
        val out = Parcel.obtain(); val back = Parcel.obtain()
        try {
            out.writeInterfaceToken(CONTROLLER)
            write(out)
            binder.transact(FIRST + method, out, back, 0)
            back.readException()
        } catch (e: Exception) {
            Log.w(TAG, "recents controller $method", e)
        } finally { out.recycle(); back.recycle() }
    }
}
