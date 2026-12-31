package dev.tenshell.mail

import android.accounts.Account
import android.accounts.AccountManager
import android.app.Activity
import android.content.Context
import android.util.Log
import dev.tenshell.system.TAG
import java.io.IOException
import javax.mail.AuthenticationFailedException
import javax.mail.MessagingException

/** The Google accounts on the phone. Their mailboxes use a token from Android instead of a password. */
object Google {
    /** Stored in place of a password for a Google mailbox. */
    const val SIGN = "\u0001google"
    private const val TYPE = "com.google"; private const val MAIL = "oauth2:https://mail.google.com/"

    fun all(c: Context): List<String> = try { AccountManager.get(c).getAccountsByType(TYPE).map { it.name } } catch (e: Exception) { emptyList() }

    /** Google shows its own permission page once. Returns null if this app gets no token. */
    fun ask(a: Activity, name: String): String? = try {
        AccountManager.get(a).getAuthToken(Account(name, TYPE), MAIL, null, a, null, null).result.getString(AccountManager.KEY_AUTHTOKEN)
    } catch (e: Exception) { Log.w(TAG, "google: $e"); null }

    /** Gets a token for [name]. [old] is a token the server rejected. Not for the main thread. */
    fun key(c: Context, name: String, old: String?): String {
        val m = AccountManager.get(c); if (old != null) m.invalidateAuthToken(TYPE, old)
        return try { m.blockingGetAuthToken(Account(name, TYPE), MAIL, true) } catch (e: IOException) { throw MessagingException("no key now", e) } catch (e: Exception) { Log.w(TAG, "google: $e"); null } ?: throw AuthenticationFailedException("no key")
    }
}
