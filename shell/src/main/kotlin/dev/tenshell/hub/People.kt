package dev.tenshell.hub

import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** Finds the contact for a phone number. */
object People {
    class One(val id: Long, val name: String, val face: Bitmap?, val dear: Boolean, val kind: String)
    private val known = ConcurrentHashMap<String, Any>()
    private var watched = false

    fun of(c: Context, number: String): One? {
        if (!watched) { watched = true; c.applicationContext.contentResolver.registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true, object : ContentObserver(Handler(Looper.getMainLooper())) { override fun onChange(self: Boolean) { known.clear() } }) }
        if (number.isBlank()) return null
        return known.getOrPut(number) {
            val at = if ('@' in number) Uri.withAppendedPath(ContactsContract.CommonDataKinds.Email.CONTENT_LOOKUP_URI, Uri.encode(number)) else Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            val id = if ('@' in number) "contact_id" else "_id"
            try {
                c.contentResolver.query(at, arrayOf(id, "display_name", "photo_thumb_uri", "starred") + if ('@' in number) emptyArray() else arrayOf("type", "label"), null, null, null)?.use {
                    if (!it.moveToFirst()) null
                    else One(it.getLong(0), it.getString(1) ?: number, it.getString(2)?.let { u -> face(c, Uri.parse(u)) }, it.getInt(3) == 1,
                        if ('@' in number) "" else ContactsContract.CommonDataKinds.Phone.getTypeLabel(c.resources, it.getInt(4), it.getString(5)).toString())
                }
            } catch (e: Exception) { null } ?: this
        } as? One
    }
    fun face(c: Context, u: Uri): Bitmap? = try { c.contentResolver.openInputStream(u)?.use(BitmapFactory::decodeStream) } catch (e: Exception) { null }
    fun name(c: Context, number: String) = if (number.isBlank()) "Private Number" else of(c, number)?.name ?: nice(number)
    fun nice(number: String): String = if (number.any(Char::isLetter)) number else PhoneNumberUtils.formatNumber(number, Locale.getDefault().country.ifEmpty { "US" }) ?: number
}
