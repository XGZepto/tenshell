package dev.tenshell.camera

import kotlin.test.Test
import kotlin.test.assertEquals

class CodesTest {
    @Test fun wifiFields() {
        val f = Codes.fields("WIFI:T:WPA;S:Cafe \\; Bar;P:a\\:b\\\\c;H:true;;")
        assertEquals(mapOf("T" to "WPA", "S" to "Cafe ; Bar", "P" to "a:b\\c", "H" to "true"), f)
    }
    @Test fun colonInsideAValue() = assertEquals("a:b", Codes.fields("WIFI:S:x;P:a:b;;")["P"])
    @Test fun readsACode() {
        val m = com.google.zxing.qrcode.QRCodeWriter().encode("https://example.com/menu", com.google.zxing.BarcodeFormat.QR_CODE, 200, 200)
        val px = IntArray(540 * 720) { n -> val x = n % 540 - 150; val y = n / 540 - 300; if (x in 0..199 && y in 0..199 && m[x, y]) 0xFF303030.toInt() else 0xFFC0C0B0.toInt() }
        assertEquals("https://example.com/menu", Codes.read(px, 540, 720)); assertEquals(null, Codes.read(IntArray(540 * 720) { -1 }, 540, 720))
    }
}
