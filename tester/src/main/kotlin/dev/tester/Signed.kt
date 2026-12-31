package dev.tester

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
import android.app.Service
import android.content.AbstractThreadedSyncAdapter
import android.content.BroadcastReceiver
import android.content.ContentProviderClient
import android.content.Context
import android.content.Intent
import android.content.SyncResult
import android.os.Bundle

/** A made-up account that keeps contacts, of the one kind besides Google that this phone takes as the default for new ones: am broadcast -n dev.tester/.Signed -a on | off */
class Signed : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val m = AccountManager.get(c); val a = Account("me@made.test", "at.bitfire.davdroid.address_book")
        if (i.action == "on") m.addAccountExplicitly(a, null, null) else m.removeAccountExplicitly(a)
    }
}

class Keeper : Service() {
    private val it by lazy {
        object : AbstractAccountAuthenticator(this) {
            override fun editProperties(r: AccountAuthenticatorResponse?, t: String?): Bundle? = null
            override fun addAccount(r: AccountAuthenticatorResponse?, t: String?, tt: String?, f: Array<out String>?, o: Bundle?): Bundle? = null
            override fun confirmCredentials(r: AccountAuthenticatorResponse?, a: Account?, o: Bundle?): Bundle? = null
            override fun getAuthToken(r: AccountAuthenticatorResponse?, a: Account?, t: String?, o: Bundle?): Bundle? = null
            override fun getAuthTokenLabel(t: String?): String? = null
            override fun updateCredentials(r: AccountAuthenticatorResponse?, a: Account?, t: String?, o: Bundle?): Bundle? = null
            override fun hasFeatures(r: AccountAuthenticatorResponse?, a: Account?, f: Array<out String>?): Bundle? = null
        }
    }
    override fun onBind(i: Intent?) = it.iBinder
}

class Syncer : Service() {
    private val it by lazy { object : AbstractThreadedSyncAdapter(this, true) { override fun onPerformSync(a: Account?, e: Bundle?, w: String?, p: ContentProviderClient?, r: SyncResult?) {} } }
    override fun onBind(i: Intent?) = it.syncAdapterBinder
}
