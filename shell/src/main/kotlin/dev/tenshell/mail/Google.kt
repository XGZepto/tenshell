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

/** The Google accounts signed in on the phone: their mailbox opens with a key that Android asks Google for, and no password. */
object Google {
    /** Kept where another mailbox has its password. */
    const val SIGN = "\u0001google"
    private const val TYPE = "com.google"; private const val MAIL = "oauth2:https://mail.google.com/"

    fun all(c: Context): List<String> = try { AccountManager.get(c).getAccountsByType(TYPE).map { it.name } } catch (e: Exception) { emptyList() }

    /** Google asks the user once, on a page of its own. Null: it gives this app no key. */
    fun ask(a: Activity, name: String): String? = try {
        AccountManager.get(a).getAuthToken(Account(name, TYPE), MAIL, null, a, null, null).result.getString(AccountManager.KEY_AUTHTOKEN)
    } catch (e: Exception) { Log.w(TAG, "google: $e"); null }

    /** A key for [name]; [old] is one the server would not have any more. Not for the main thread. */
    fun key(c: Context, name: String, old: String?): String {
        val m = AccountManager.get(c); if (old != null) m.invalidateAuthToken(TYPE, old)
        return try { m.blockingGetAuthToken(Account(name, TYPE), MAIL, true) } catch (e: IOException) { throw MessagingException("no key now", e) } catch (e: Exception) { Log.w(TAG, "google: $e"); null } ?: throw AuthenticationFailedException("no key")
    }
}
