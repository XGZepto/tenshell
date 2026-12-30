package dev.tenshell.system

import android.content.ComponentName
import android.content.Context

/** One package holds several apps of ours: each goes by its page's name, others by their package. */
object Own {
    private const val US = "dev.tenshell"
    /** Android's apps that ours stand in for; their pictures are ours too. */
    private val INSTEAD = mapOf("MessagesActivity" to "com.android.messaging", "PhoneActivity" to "com.android.dialer", "CallActivity" to "com.android.dialer", "ContactsActivity" to "com.android.contacts", "MailActivity" to "mail")
    fun id(c: ComponentName?): String = c?.let { if (it.packageName == US) US + "/" + it.className.substringAfterLast('.') else it.packageName } ?: ""
    fun app(id: String) = id.startsWith("$US/") && id != "$US/HomeActivity" && id != "$US/Unlock"
    /** The app a page belongs to that other apps open by itself: a call, a contact's card. */
    fun main(id: String) = id.replace("CallActivity", "PhoneActivity").replace("CardActivity", "ContactsActivity")
    fun picture(id: String) = INSTEAD[id.substringAfter('/')] ?: id
    fun hidden(c: Context, app: String) = INSTEAD.any { (k, v) -> v == app && PLACES[k]?.let { p -> try { c.packageManager.getActivityInfo(ComponentName(US, "$US.$p.$k"), 0); true } catch (e: Exception) { false } } == true }
    private val PLACES = mapOf("MessagesActivity" to "texts", "PhoneActivity" to "phone", "ContactsActivity" to "people", "MailActivity" to "mail")
    fun name(c: Context, comp: ComponentName?): String = try {
        c.packageManager.run { if (comp!!.packageName == US) getActivityInfo(comp, 0).loadLabel(this) else getApplicationLabel(getApplicationInfo(comp.packageName, 0)) }.toString()
    } catch (e: Exception) { comp?.packageName ?: "" }
}
