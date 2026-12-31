package dev.tester

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.Conference
import android.telecom.Connection
import android.telecom.ConnectionRequest
import android.telecom.ConnectionService
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log

/**
 * A fake silent phone line: am broadcast -n dev.tester/.Ring -a on | in --es n 5550101 | up | end |
 * busy | fail | wait
 */
class Ring : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val t = c.getSystemService(TelecomManager::class.java); val h = handle(c)
        when (i.action) {
            "on" -> t.registerPhoneAccount(PhoneAccount.builder(h, "Test line").setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER).addSupportedUriScheme("tel").build())
            "two" -> t.registerPhoneAccount(PhoneAccount.builder(second(c), "Second line").setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER).addSupportedUriScheme("tel").build())
            "off" -> { t.unregisterPhoneAccount(h); t.unregisterPhoneAccount(second(c)) }
            "in" -> t.addNewIncomingCall(h, Bundle().apply { putParcelable(TelecomManager.EXTRA_INCOMING_CALL_ADDRESS, Uri.fromParts("tel", i.getStringExtra("n") ?: "5550101", null)) })
            "up" -> all.lastOrNull { it.state == Connection.STATE_DIALING }?.setActive()
            "end" -> all.lastOrNull()?.over(DisconnectCause.REMOTE)
            "miss" -> all.lastOrNull()?.over(DisconnectCause.MISSED)
            "busy" -> all.lastOrNull()?.over(DisconnectCause.BUSY)
            "fail" -> all.lastOrNull()?.over(DisconnectCause.ERROR, "Not registered on network")
            "drop" -> all.lastOrNull()?.over(DisconnectCause.ERROR)
            "wait" -> all.lastOrNull()?.setPostDialWait(i.getStringExtra("n") ?: "1234")
            "all" -> { all.toList().forEach { it.over(DisconnectCause.REMOTE) }; Both.up?.gone(); Both.up = null }
        }
    }
    companion object {
        val all = ArrayList<One>()
        fun second(c: Context) = PhoneAccountHandle(ComponentName(c, Wire::class.java), "second")
        fun handle(c: Context) = PhoneAccountHandle(ComponentName(c, Wire::class.java), "test")
    }
}

class One(r: ConnectionRequest, private val out: Boolean) : Connection() {
    init { setAddress(r.address, TelecomManager.PRESENTATION_ALLOWED); connectionCapabilities = CAPABILITY_HOLD or CAPABILITY_SUPPORT_HOLD or CAPABILITY_MUTE; Ring.all += this }
    /** A disconnect cause without a tone, so nothing beeps. */
    fun over(code: Int, why: String? = null) { Ring.all -= this; setDisconnected(DisconnectCause(code, why, why, "")); destroy() }
    override fun onAnswer() = setActive()
    override fun onReject() = over(DisconnectCause.REJECTED)
    override fun onDisconnect() = over(DisconnectCause.LOCAL)
    override fun onHold() { setOnHold(); meet() }
    override fun onUnhold() { setActive(); meet() }
    fun meet() { for (a in Ring.all) a.setConferenceableConnections(Ring.all.filter { it !== a }) }
    override fun onPlayDtmfTone(c: Char) { Log.i("tester", "tone $c") }
    override fun onStopDtmfTone() { Log.i("tester", "tone off") }
    override fun onPostDialContinue(yes: Boolean) { Log.i("tester", "post dial $yes") }
}

class Both(h: PhoneAccountHandle) : Conference(h) {
    companion object { var up: Both? = null }
    fun gone() { setDisconnected(DisconnectCause(DisconnectCause.REMOTE)); destroy() }
    init { up = this; connectionCapabilities = Connection.CAPABILITY_HOLD or Connection.CAPABILITY_SUPPORT_HOLD or Connection.CAPABILITY_MUTE; setActive() }
    override fun onDisconnect() { connections.toList().forEach { (it as One).over(DisconnectCause.LOCAL) }; setDisconnected(DisconnectCause(DisconnectCause.LOCAL)); destroy() }
    override fun onHold() { connections.forEach { it.setOnHold() }; setOnHold() }
    override fun onUnhold() { connections.forEach { it.setActive() }; setActive() }
}

class Wire : ConnectionService() {
    override fun onCreateIncomingConnection(h: PhoneAccountHandle?, r: ConnectionRequest): Connection = One(r, false).apply { setRinging(); meet() }
    override fun onCreateOutgoingConnection(h: PhoneAccountHandle?, r: ConnectionRequest): Connection = One(r, true).apply { Log.i("tester", "out by ${h?.id}"); setDialing(); meet() }
    private fun meet() { val l = Ring.all; for (a in l) a.setConferenceableConnections(l.filter { it !== a }) }
    override fun onConference(a: Connection, b: Connection) { Both(Ring.handle(this)).apply { addConnection(a); addConnection(b); a.setActive(); b.setActive(); addConference(this) } }
}
