package dev.tenshell.mail

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import dev.tenshell.kit.AppActivity
import dev.tenshell.kit.Page
import dev.tenshell.system.homeIntent

/**
 * Email opened from outside the Hub, to write a message or set up the first mailbox. The rest is in
 * the Hub.
 */
class MailActivity : AppActivity() {
    override fun first(): Page {
        val i = intent; val d = i.data
        @Suppress("UNCHECKED_CAST") val files = when (i.action) { Intent.ACTION_SEND -> listOfNotNull(i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)); Intent.ACTION_SEND_MULTIPLE -> i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty(); else -> emptyList() }
        fun some(k: String) = i.getStringArrayExtra(k).orEmpty().mapNotNull { Whose.written(it) }
        return when {
            Letters.of(this).boxes().isEmpty() -> AddPage(this)
            d?.scheme == "mailto" && d.toString().length > 7 && i.extras?.keySet().orEmpty().none { it == Intent.EXTRA_TEXT || it == Intent.EXTRA_SUBJECT } -> WritePage.mailto(this, null, d)
            else -> WritePage(this, null, to = some(Intent.EXTRA_EMAIL) + listOfNotNull(d?.schemeSpecificPart?.substringBefore('?')?.let(Whose::written)), cc = some(Intent.EXTRA_CC), bcc = some(Intent.EXTRA_BCC), about = i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty(), says = i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty(), files = files)
        }
    }
    override fun onCreate(saved: Bundle?) {
        Post.start(this)
        if (intent.action == Intent.ACTION_MAIN && Letters.of(this).boxes().isNotEmpty()) { super.onCreate(saved); startActivity(homeIntent(this).putExtra("talk", "mail")); finishAndRemoveTask(); return }
        super.onCreate(saved); pages.out = { finishAndRemoveTask() }
    }
    /** The first mailbox is set up, so open the requested message, if there was one. */
    fun ready(): Boolean { if (intent.action == Intent.ACTION_MAIN) return false; recreate(); return true }
}
