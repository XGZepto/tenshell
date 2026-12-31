package dev.tester

import android.content.Context
import android.content.Intent
import java.util.Calendar

/** As root: CLASSPATH=<apk> app_process / dev.tester.Text 5550101 "Words". A text handed to the phone's text app as the telephone would: a real packet, no network. */
object Text {
    @JvmStatic fun main(a: Array<String>) {
        val at = Class.forName("android.app.ActivityThread"); android.os.Looper.prepareMainLooper()
        val c = at.getMethod("getSystemContext").invoke(at.getMethod("systemMain").invoke(null)) as Context
        c.sendBroadcast(Intent("android.provider.Telephony.SMS_DELIVER").setPackage(a.getOrElse(2) { "dev.tenshell" }).putExtra("pdus", arrayOf(packet(a[0], a[1]))).putExtra("format", "3gpp").putExtra("subscription", -1))
        println("handed over"); Thread.sleep(500); System.exit(0)
    }
    /** One short message, delivered, in two-byte letters. */
    private fun packet(from: String, words: String): ByteArray {
        val out = ArrayList<Int>(); val digits = from.filter(Char::isDigit); val even = if (digits.length % 2 == 0) digits else digits + "f"
        out += 0; out += 4; out += digits.length; out += if (from.startsWith("+")) 0x91 else 0x81
        for (p in even.chunked(2)) out += ("" + p[1] + p[0]).toInt(16)
        out += 0; out += 8
        val t = Calendar.getInstance()
        for (n in listOf(t[Calendar.YEAR] % 100, t[Calendar.MONTH] + 1, t[Calendar.DAY_OF_MONTH], t[Calendar.HOUR_OF_DAY], t[Calendar.MINUTE], t[Calendar.SECOND], t.timeZone.getOffset(t.timeInMillis) / 900000)) out += (n % 10 shl 4) or n / 10
        val b = words.toByteArray(Charsets.UTF_16BE); out += b.size; for (x in b) out += x.toInt()
        return ByteArray(out.size) { out[it].toByte() }
    }
}
