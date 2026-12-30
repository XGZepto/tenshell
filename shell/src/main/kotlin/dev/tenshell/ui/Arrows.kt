package dev.tenshell.ui

import android.view.KeyEvent
import android.view.View

/** After a touch Android spends the trackpad's first move on leaving its touch mode. This takes that move before it does. */
fun View.early(code: Int, e: KeyEvent, act: (Int, KeyEvent) -> Boolean): Boolean =
    isInTouchMode && code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT && (e.action != KeyEvent.ACTION_DOWN || act(code, e))

/** Volume and music keys: never ours, whatever stands in front. */
fun loud(code: Int) = when (code) {
    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> true
    else -> KeyEvent.isMediaSessionKey(code)
}
