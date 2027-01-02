package dev.tenshell.ui

import android.view.KeyEvent
import android.view.View

/** After a touch, Android uses the first trackpad move to leave touch mode. This handles that move first. */
fun View.early(code: Int, e: KeyEvent, act: (Int, KeyEvent) -> Boolean): Boolean =
    isInTouchMode && code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT && (e.action != KeyEvent.ACTION_DOWN || act(code, e))

/** Volume and media keys, which we never handle. */
fun loud(code: Int) = when (code) {
    KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE -> true
    else -> KeyEvent.isMediaSessionKey(code)
}

/** Closes a panel when Back is released. Closing on the press would send the release to the app below. */
inline fun back(e: KeyEvent, act: () -> Unit): Boolean {
    if (e.keyCode != KeyEvent.KEYCODE_BACK) return false
    if (e.action == KeyEvent.ACTION_UP && !e.isCanceled) act()
    return true
}
