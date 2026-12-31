package dev.tenshell.system

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

/** Our side of Android's PIN pad: what kind it is, and what it says to what was typed. */
class Pad(private val context: Context, private val told: (kind: Int, word: String?) -> Unit, private val refused: (String) -> Unit, private val taken: () -> Unit) {
    var kind = FIGURES; private set
    /** Android's pad stands; what was entered before that waits for it. */
    private var there = false; private var early: CharArray? = null
    private var keys: Messenger? = null
    private val here = Messenger(Handler(Looper.getMainLooper()) { m ->
        when (m.what) {
            KIND -> {
                keys = m.replyTo; if (m.arg1 != NONE) { kind = m.arg1; there = true }
                told(m.arg1, m.data.getString("word"))
                if (there) early?.let { early = null; enter(it) }
            }
            YES -> taken()
            NO -> refused(m.data.getString("word").orEmpty())
        }
        true
    })

    /** Asks the service that can reach the pad. */
    fun look() { there = false; context.sendBroadcast(Intent(Keys.PAD).setPackage(context.packageName).putExtra("to", here).addFlags(Intent.FLAG_RECEIVER_FOREGROUND)) }
    /** Another go: nothing waits from the last. */
    fun fresh() { there = false; early?.fill(' '); early = null }

    /** Straight to the service, in its own process: never through a broadcast. */
    fun enter(what: CharArray) {
        if (!there) { early = what; return }
        try { keys?.send(Message.obtain(null, ENTER).apply { data = Bundle().apply { putCharArray("typed", what) } }) ?: refused("Try again") } catch (e: RemoteException) { keys = null; refused("Try again") }
        what.fill(' ')
    }

    companion object {
        const val NONE = 0; const val FIGURES = 1; const val WORDS = 2; const val SIM = 3; const val OTHER = 4
        internal const val KIND = 1; internal const val ENTER = 2; internal const val NO = 3; internal const val YES = 4
    }
}

/** The service's side: Android's pad lies under our page, and its keys are pressed one by one. */
internal class PadKeys(private val service: AccessibilityService) {
    private val guard = service.getSystemService(android.app.KeyguardManager::class.java)
    private val thread = HandlerThread("pad").apply { start() }
    private var to: Messenger? = null
    private val work = Handler(thread.looper)
    private val here = Messenger(Handler(thread.looper) { m -> if (m.what == Pad.ENTER) enter(m.data.getCharArray("typed") ?: CharArray(0)); true })

    fun close() { thread.quitSafely() }

    private fun find(id: String): AccessibilityNodeInfo? = service.windows.firstNotNullOfOrNull { w -> w.root?.takeIf { it.packageName == UI }?.findAccessibilityNodeInfosByViewId("$UI:id/$id")?.firstOrNull() }

    fun look(m: Messenger) { to = m; work.removeCallbacksAndMessages(null); work.post { ask(0) } }

    /** The pad takes a moment to come. */
    private fun ask(n: Int) {
        service.clearCache()
        val kind = when { find("simPinEntry") != null || find("pukEntry") != null -> Pad.SIM; find("key0") != null -> Pad.FIGURES; find("passwordEntry") != null -> Pad.WORDS; find("lockPatternView") != null -> Pad.OTHER; else -> Pad.NONE }
        if (kind == Pad.NONE && n < 40) { work.postDelayed({ ask(n + 1) }, 50); return }
        Log.i(TAG, "pad: kind $kind after $n")
        if (!shut()) quiet = word()
        say(Pad.KIND, kind, word().takeIf { shut() })
        if (shut()) count()
    }

    private fun word() = find("bouncer_primary_message_area")?.text?.toString().orEmpty()
    /** Too many tries: it takes nothing for a while. */
    private fun shut() = (find("key0") ?: find("passwordEntry"))?.isEnabled == false
    private fun say(what: Int, kind: Int, word: String?) { try { to?.send(Message.obtain(null, what, kind, 0).apply { replyTo = here; data = Bundle().apply { putString("word", word) } }) } catch (e: RemoteException) { to = null } }

    private fun enter(typed: CharArray) {
        service.clearCache(); val short = typed.size < 4; val sim = find("simPinEntry") != null || find("pukEntry") != null
        val entry = find("passwordEntry")
        if (entry != null) {
            entry.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, String(typed)) })
            entry.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        } else {
            hush {
                find("delete_button")?.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
                for (d in typed) find("key$d")?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                find("key_enter")?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
        }
        typed.fill(' ')
        // It asks its keeper, then opens, or empties itself and says so.
        val from = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - from < 4000) {
            SystemClock.sleep(25)
            // It opens the phone first and takes its time to go: ours need not wait for that.
            if (!sim && !guard.isDeviceLocked) { Log.i(TAG, "pad: taken after ${SystemClock.uptimeMillis() - from}"); say(Pad.YES, 0, null); return }
            service.clearCache()
            if (find("key0") == null && find("passwordEntry") == null) return
            val w = word(); val left = (find("pinEntry") ?: find("simPinEntry") ?: find("passwordEntry"))?.let { if (it.isShowingHintText) 0 else it.text?.length ?: 0 } ?: 0
            // Of one that is too short it says nothing, it only empties itself; so it does on its way out after the right one.
            if (left == 0 && !shut() && (w.isNotEmpty() && w != quiet || short && SystemClock.uptimeMillis() - from > 300) || shut() && w.any { it.isDigit() }) { Log.i(TAG, "pad: refused after ${SystemClock.uptimeMillis() - from} ms"); say(Pad.NO, 0, if (shut()) w else if (sim || find("key0") != null) "Incorrect PIN" else "Incorrect password"); if (shut()) count(); return }
        }
        say(Pad.NO, 0, "Try again")
    }
    /** Android's keys click when they are pressed from here too, all at once: ours clicked already, each in its time. */
    private fun hush(press: () -> Unit) {
        val on = Settings.System.getInt(service.contentResolver, CLICKS, 1) != 0
        if (on) { kept.edit().putBoolean(CLICKS, true).commit(); clicks(false) }
        try { press() } finally { if (on) { SystemClock.sleep(25); loud() } }
    }
    private val kept = service.createDeviceProtectedStorageContext().getSharedPreferences("pad", 0)
    private fun clicks(on: Boolean) { try { Settings.System.putInt(service.contentResolver, CLICKS, if (on) 1 else 0) } catch (e: RuntimeException) { Log.w(TAG, "clicks: $e") } }
    private fun loud() { clicks(true); kept.edit().remove(CLICKS).apply() }
    /** Stopped in the middle of it: the phone gets its clicks back. */
    init { work.post { if (kept.getBoolean(CLICKS, false)) loud() } }

    /** What the pad says before anything was typed. */
    private var quiet = ""
    private fun count() { work.postDelayed({ service.clearCache(); if (shut()) { say(Pad.KIND, Pad.NONE, word()); count() } else say(Pad.KIND, Pad.NONE, null) }, 500) }

    private companion object { const val UI = "com.android.systemui"; const val CLICKS = Settings.System.SOUND_EFFECTS_ENABLED }
}
