package dev.tenshell.camera

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer

/** Reads QR codes and barcodes in the viewfinder. */
internal object Codes {
    private val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.TRY_HARDER to true)) }
    fun read(b: Bitmap): String? { val px = IntArray(b.width * b.height); b.getPixels(px, 0, b.width, 0, 0, b.width, b.height); return read(px, b.width, b.height) }
    fun read(px: IntArray, w: Int, h: Int): String? {
        return try { reader.decodeWithState(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(w, h, px)))).text?.takeIf { it.isNotBlank() } } catch (e: ReaderException) { null } finally { reader.reset() }
    }

    /** What a code offers: a heading, a second line, an icon and what opens. No [open] means that the text is copied. */
    class Offer(val title: String, val text: String, val icon: String, val open: Intent?)

    private val OPENS = mapOf("http" to ("Open Website" to "globe"), "https" to ("Open Website" to "globe"), "tel" to ("Call" to "phone"), "sms" to ("Send Text Message" to "chat-circle-text"), "smsto" to ("Send Text Message" to "chat-circle-text"), "mailto" to ("Send Email" to "envelope"), "geo" to ("Show on Map" to "map-pin"), "upi" to ("Open Payment" to "qr-code"), "market" to ("Open in Store" to "download-simple"))

    fun offer(code: String): Offer {
        wifi(code)?.let { return it }
        val u = Uri.parse(code.trim()); val kind = u.scheme?.lowercase()
        val known = OPENS[kind] ?: return Offer("Copy Text", code.replace('\n', ' '), "qr-code", null)
        // Only the part that decides where a link leads is shown first.
        val text = if (kind == "http" || kind == "https") (u.host ?: code) + (u.path ?: "") else Uri.decode(u.schemeSpecificPart ?: code).substringBefore('?')
        val open = when (kind) { "tel" -> Intent(Intent.ACTION_DIAL, u); "sms", "smsto", "mailto" -> Intent(Intent.ACTION_SENDTO, u); else -> Intent(Intent.ACTION_VIEW, u.normalizeScheme()).addCategory(Intent.CATEGORY_BROWSABLE) }
        return Offer(known.first, text, known.second, open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    /** The fields of a code such as WIFI:T:WPA;S:name;P:password;; where a backslash keeps the next character. */
    fun fields(code: String): Map<String, String> {
        val out = HashMap<String, String>(); val now = StringBuilder(); var key: String? = null; var n = code.indexOf(':') + 1
        while (n < code.length) {
            val ch = code[n++]
            when {
                ch == '\\' && n < code.length -> now.append(code[n++])
                ch == ':' && key == null -> { key = now.toString().uppercase(); now.clear() }
                ch == ';' -> { key?.let { out[it] = now.toString() }; key = null; now.clear() }
                else -> now.append(ch)
            }
        }
        return out
    }

    private fun wifi(code: String): Offer? {
        if (!code.startsWith("WIFI:", true)) return null
        val f = fields(code); val name = f["S"]?.takeIf { it.isNotEmpty() } ?: return null; val pass = f["P"].orEmpty()
        val net = try {
            android.net.wifi.WifiNetworkSuggestion.Builder().setSsid(name).setIsHiddenSsid(f["H"].equals("true", true)).apply {
                when { pass.isEmpty() -> {}; f["T"].equals("SAE", true) -> setWpa3Passphrase(pass); else -> setWpa2Passphrase(pass) }
            }.build()
        } catch (e: IllegalArgumentException) { return null }
        return Offer("Join Wi-Fi Network", name, "wifi-high", Intent(android.provider.Settings.ACTION_WIFI_ADD_NETWORKS).putParcelableArrayListExtra(android.provider.Settings.EXTRA_WIFI_NETWORK_LIST, arrayListOf(net)))
    }
}
