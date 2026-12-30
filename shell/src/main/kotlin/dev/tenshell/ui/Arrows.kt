package dev.tenshell.ui

import android.view.KeyEvent
import android.view.View

/** After a touch Android spends the trackpad's first move on leaving its touch mode. This takes that move before it does. */
fun View.early(code: Int, e: KeyEvent, act: (Int, KeyEvent) -> Boolean): Boolean =
    isInTouchMode && code in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT && (e.action != KeyEvent.ACTION_DOWN || act(code, e))
