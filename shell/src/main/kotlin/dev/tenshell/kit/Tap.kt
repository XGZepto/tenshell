package dev.tenshell.kit

import android.view.KeyEvent

/** The BlackBerry key acts as it is let go: held, it calls the assistant instead, and nothing may have opened by then. */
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
