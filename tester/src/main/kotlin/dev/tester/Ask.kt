package dev.tester

import android.app.Activity
import android.os.Bundle

/** Asks for the permissions named in the extra "p", separated by commas. */
class Ask : Activity() {
    override fun onCreate(saved: Bundle?) { super.onCreate(saved); requestPermissions(intent.getStringExtra("p")!!.split(',').map { "android.permission.$it" }.toTypedArray(), 1) }
    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) { super.onRequestPermissionsResult(code, p, r); finish() }
}
