package dev.tenshell.people

import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.provider.ContactsContract

/** Where contacts are kept: on the phone, or with an account that takes them. */
object Accounts {
    class Place(val name: String?, val type: String?, val label: String)
    /** The phone keeps them itself, by whatever name. */
    private fun own(c: Context, type: String?) = type == null || try { AccountManager.get(c).authenticatorTypes.none { it.type == type } } catch (e: Exception) { false }
    fun label(c: Context, type: String?, name: String?): String = if (own(c, type)) "Local Contacts" else {
        val app = try { AccountManager.get(c).authenticatorTypes.firstOrNull { it.type == type }?.let { c.packageManager.getText(it.packageName, it.labelId, null)?.toString() } } catch (e: Exception) { null }
        listOfNotNull(app, name?.takeIf { it != app }).joinToString(", ").ifEmpty { "Local Contacts" }
    }
    /** The account Android has been told to keep new contacts with. While there is one it takes none for the phone alone. */
    private fun set(c: Context) = try { ContactsContract.RawContacts.DefaultAccount.getDefaultAccountForNewContacts(c.contentResolver).takeIf { it.state == ContactsContract.RawContacts.DefaultAccount.DefaultAccountAndState.DEFAULT_ACCOUNT_STATE_CLOUD }?.account } catch (e: Exception) { null }
    private fun synced(c: Context) = try {
        val takes = ContentResolver.getSyncAdapterTypes().filter { it.authority == ContactsContract.AUTHORITY && it.supportsUploading() }.map { it.accountType }.toSet()
        AccountManager.get(c).accounts.filter { it.type in takes }.map { Place(it.name, it.type, label(c, it.type, it.name)) }
    } catch (e: Exception) { emptyList() }
    /** Those one can write to, the one for new contacts first. */
    fun all(c: Context): List<Place> {
        val l = synced(c); val at = set(c) ?: return l + Place(null, null, "Local Contacts")
        return listOf(l.firstOrNull { it.name == at.name && it.type == at.type } ?: Place(at.name, at.type, label(c, at.type, at.name))) + l.filter { it.name != at.name || it.type != at.type }
    }
    fun writes(c: Context, r: Raw) = own(c, r.type) || all(c).any { it.type == r.type }
}
