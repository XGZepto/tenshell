package dev.tenshell.kit

import android.view.KeyEvent

/** The BlackBerry key acts on release. Holding it opens the assistant, so nothing may open on key down. */
class Tap {
    private var down = false

    fun of(e: KeyEvent, act: (KeyEvent) -> Unit): Boolean {
        if (e.action == KeyEvent.ACTION_DOWN) { if (e.repeatCount == 0) down = true; return true }
        val mine = down && !e.isCanceled && e.eventTime - e.downTime < HOLD
        down = false
        if (mine) act(KeyEvent(e.eventTime, e.eventTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 0, e.metaState, e.deviceId, e.scanCode, e.flags, e.source))
        return true
    }

    companion object { const val HOLD = 500L }
}
