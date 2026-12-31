package dev.tenshell.phone

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import dev.tenshell.system.Go

/** Placing calls. */
object Dial {
    const val GREEN = 0xFF779933.toInt(); const val RED = 0xFFFF3333.toInt()

    fun call(c: Context, number: String) {
        val n = number.trim(); if (n.isEmpty()) return
        val phone = c.getSystemService(TelephonyManager::class.java)
        // Secret codes such as *#*#4636#*#* run on the phone. Others, such as *100#, go to the network.
        Regex("""\*#\*#(\d+)#\*#\*""").matchEntire(n)?.let { try { phone.sendDialerSpecialCode(it.groupValues[1]) } catch (e: Exception) {}; return }
        try { c.getSystemService(TelecomManager::class.java).placeCall(Uri.fromParts("tel", n, null), Bundle()) } catch (e: Exception) { android.util.Log.w("tenshell", "call", e) }
    }
    fun voicemail(c: Context) {
        val n = try { c.getSystemService(TelephonyManager::class.java).voiceMailNumber } catch (e: SecurityException) { null }
        if (!n.isNullOrEmpty()) { call(c, n); return }
        try { c.startActivity(Intent(TelephonyManager.ACTION_CONFIGURE_VOICEMAIL), Go.plain()) } catch (e: Exception) {}
    }
    fun emergency(c: Context, number: String) = try { c.getSystemService(TelephonyManager::class.java).isEmergencyNumber(number) } catch (e: Exception) { number in setOf("112", "911", "999") }
    fun imei(c: Context): List<String> = try { c.getSystemService(TelephonyManager::class.java).let { t -> (0 until t.activeModemCount).mapNotNull { t.getImei(it) } } } catch (e: Exception) { emptyList() }
    fun text(c: Context, number: String) { try { c.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).setPackage(c.packageName), Go.plain()) } catch (e: Exception) {} }
}

/** The speed dial tiles on the Calls page, voicemail first. */
class Speed(c: Context) {
    private val kept = c.getSharedPreferences("phone", Context.MODE_PRIVATE)
    var all: List<String> = kept.getString("speed", VOICEMAIL)!!.split('\n').filter { it.isNotEmpty() }; private set
    private fun keep(l: List<String>) { all = l; kept.edit().putString("speed", l.joinToString("\n")).apply() }
    fun add(number: String): Boolean { if (all.any { it == number || dev.tenshell.people.Match.same(it, number) }) return false; keep(all + number); return true }
    fun remove(number: String) = keep(all - number)
    fun mail(on: Boolean) = keep((all - VOICEMAIL).let { if (on) listOf(VOICEMAIL) + it else it })
    companion object { const val VOICEMAIL = "voicemail" }
}
