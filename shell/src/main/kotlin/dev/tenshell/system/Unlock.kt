package dev.tenshell.system

import android.app.Activity
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log

/** Nothing to see: asks Android to unlock, which brings up its PIN pad when there is one, then opens what was tapped. */
class Unlock : Activity() {
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        // It is carried off the screen as any app is: not a line of it may be seen.
        window.attributes = window.attributes.apply { alpha = 0f }
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                try {
                    intent.getParcelableExtra(THEN, PendingIntent::class.java)?.send(Go.plain())
                    intent.getParcelableExtra(PAGE, Intent::class.java)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Go.plain()) }
                } catch (e: Exception) { Log.w(TAG, "after unlocking: $e") }
                finish()
            }
            override fun onDismissCancelled() = finish()
            override fun onDismissError() { Log.i(TAG, "unlock: nothing to dismiss"); onDismissSucceeded() }
        })
    }

    override fun finish() { super.finish(); overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0) }

    companion object {
        private const val THEN = "then"; private const val PAGE = "page"
        fun ask(context: Context, then: PendingIntent? = null, page: Intent? = null) = context.startActivity(
            Intent(context, Unlock::class.java).putExtra(THEN, then).putExtra(PAGE, page)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS),
        )
    }
}
