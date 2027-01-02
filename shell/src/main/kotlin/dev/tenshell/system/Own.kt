package dev.tenshell.system

import android.content.ComponentName
import android.content.Context

/** Our apps share one package, so they are identified by activity name. Other apps use their package name. */
object Own {
    private const val US = "dev.tenshell"
    /** Android apps that ours replace. Their icons are used for ours. */
    private val INSTEAD = mapOf("MessagesActivity" to "com.android.messaging", "PhoneActivity" to "com.android.dialer", "CallActivity" to "com.android.dialer", "ContactsActivity" to "com.android.contacts", "MailActivity" to "mail", "CameraActivity" to "org.lineageos.aperture")
    fun id(c: ComponentName?): String = c?.let { if (it.packageName == US) US + "/" + it.className.substringAfterLast('.') else it.packageName } ?: ""
    fun app(id: String) = id.startsWith("$US/") && id != "$US/HomeActivity" && id != "$US/Unlock"
    /** Maps a page that other apps open directly, such as a call or contact card, to its main app. */
    fun main(id: String) = id.replace("CallActivity", "PhoneActivity").replace("CardActivity", "ContactsActivity")
    fun picture(id: String) = INSTEAD[id.substringAfter('/')] ?: id
    fun hidden(c: Context, app: String) = INSTEAD.any { (k, v) -> v == app && PLACES[k]?.let { p -> try { c.packageManager.getActivityInfo(ComponentName(US, "$US.$p.$k"), 0); true } catch (e: Exception) { false } } == true }
    private val PLACES = mapOf("MessagesActivity" to "texts", "PhoneActivity" to "phone", "ContactsActivity" to "people", "MailActivity" to "mail", "CameraActivity" to "camera")
    fun name(c: Context, comp: ComponentName?): String = try {
        c.packageManager.run { if (comp!!.packageName == US) getActivityInfo(comp, 0).loadLabel(this) else getApplicationLabel(getApplicationInfo(comp.packageName, 0)) }.toString()
    } catch (e: Exception) { comp?.packageName ?: "" }
}
