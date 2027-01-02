package dev.tenshell.system

import android.content.ComponentName
import android.content.Context

/** Our apps share one package, so they are identified by activity name. Other apps use their package name. */
object Own {
    private const val US = "dev.tenshell"
    /** Android apps that ours replace. Their icons are used for ours. */
    private val INSTEAD = mapOf("MessagesActivity" to "com.android.messaging", "PhoneActivity" to "com.android.dialer", "CallActivity" to "com.android.dialer", "ContactsActivity" to "com.android.contacts", "MailActivity" to "mail", "CameraActivity" to "org.lineageos.aperture", "CalcActivity" to "com.android.calculator2", "CalendarActivity" to "org.lineageos.etar", "ClockActivity" to "com.android.deskclock", "PicturesActivity" to "org.lineageos.glimpse")
    fun id(c: ComponentName?): String = c?.let { if (it.packageName == US) US + "/" + it.className.substringAfterLast('.') else it.packageName } ?: ""
    fun app(id: String) = id.startsWith("$US/") && id != "$US/HomeActivity" && id != "$US/Unlock"
    /** Maps a page that other apps open directly, such as a call or contact card, to its main app. */
    fun main(id: String) = id.replace("CallActivity", "PhoneActivity").replace("CardActivity", "ContactsActivity").replace("EventActivity", "CalendarActivity")
    fun picture(id: String) = INSTEAD[id.substringAfter('/')] ?: id
    fun hidden(c: Context, app: String) = INSTEAD.any { (k, v) -> v == app && PLACES[k]?.let { p -> try { c.packageManager.getActivityInfo(ComponentName(US, "$US.$p.$k"), 0); true } catch (e: Exception) { false } } == true }
    /** Changes saved component names of an Android app to ours that replaces it, so the icon keeps its place on the home screen. */
    fun moved(c: Context, saved: String) = INSTEAD.entries.fold(saved) { s, (k, v) -> val at = PLACES[k]; if (at != null && hidden(c, v)) s.replace(Regex("(?<![\\w.])" + Regex.escape(v) + "/[^\t\n]+"), "$US/.$at.$k") else s }
    private val PLACES = mapOf("MessagesActivity" to "texts", "PhoneActivity" to "phone", "ContactsActivity" to "people", "MailActivity" to "mail", "CameraActivity" to "camera", "CalcActivity" to "calc", "CalendarActivity" to "cal", "ClockActivity" to "clock", "PicturesActivity" to "pics")
    fun name(c: Context, comp: ComponentName?): String = try {
        c.packageManager.run { if (comp!!.packageName == US) getActivityInfo(comp, 0).loadLabel(this) else getApplicationLabel(getApplicationInfo(comp.packageName, 0)) }.toString()
    } catch (e: Exception) { comp?.packageName ?: "" }
}
