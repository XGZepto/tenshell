package dev.tenshell.system

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.provider.Settings
import android.util.Log

/** A Quick Settings switch. The icon toggles it and the name opens its settings. [single] makes it one button. */
class Tile(val id: String, val icon: String, val name: String, val on: () -> Boolean = { false }, val second: () -> String? = { null }, val single: Boolean = false, val page: () -> Unit, val press: () -> Unit)

/** All switches, which are shown and their order. The default follows BlackBerry 10. */
object Tiles {
    class Kind(val id: String, val icon: String, val name: String, val first: Boolean)
    val all = listOf(
        Kind("mobile", "qs-mobile", "Mobile Network", true), Kind("wifi", "qs-wifi", "Wi-Fi", true), Kind("flashlight", "qs-flashlight", "Flashlight", true), Kind("alarm", "qs-alarm", "Alarm", true),
        Kind("notifications", "qs-notifications", "Notifications", true), Kind("bluetooth", "qs-bluetooth", "Bluetooth", true), Kind("saving", "qs-saving", "Battery Saving Mode", true), Kind("monitor", "qs-monitor", "Device Monitor", true),
        Kind("airplane", "qs-airplane", "Airplane Mode", true),
        Kind("nfc", "qs-nfc", "NFC", false), Kind("hotspot", "qs-hotspot", "Mobile Hotspot", false), Kind("location", "qs-location", "Location Services", false),
    )
    private const val FILE = "tiles"
    private var order: List<String>? = null; private var off: Set<String>? = null

    private fun file(c: Context) = c.createDeviceProtectedStorageContext().getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private fun load(c: Context) {
        if (order != null) return
        val f = file(c); val kept = f.getString("order", null)?.split(' ').orEmpty().filter { k -> all.any { it.id == k } }
        order = kept + all.map { it.id }.filter { it !in kept }
        off = f.getStringSet("off", null) ?: all.filter { !it.first }.map { it.id }.toSet()
    }
    fun list(c: Context): List<Kind> { load(c); return order!!.map { k -> all.first { it.id == k } } }
    fun shown(c: Context, id: String): Boolean { load(c); return id !in off!! }
    fun show(c: Context, id: String, yes: Boolean) { load(c); off = if (yes) off!! - id else off!! + id; file(c).edit().putStringSet("off", off).apply() }
    fun arrange(c: Context, ids: List<String>) { load(c); order = ids; file(c).edit().putString("order", ids.joinToString(" ")).apply() }
    fun restore(c: Context) { order = null; file(c).edit().clear().commit(); load(c) }

    /** Opens the display settings. */
    fun display(c: Context, away: () -> Unit): () -> Unit = { away(); try { c.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Go.plain()) } catch (e: Exception) { Log.w(TAG, "display settings: $e") } }

    /** Builds the shown switches, with Settings first. */
    fun make(c: Context, s: Status, away: () -> Unit): List<Tile> {
        fun go(i: Intent) { away(); try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), Go.plain()) } catch (e: Exception) { Log.w(TAG, "open $i: $e") } }
        fun go(action: String): () -> Unit = { go(Intent(action)) }
        fun one(k: Kind): Tile? = when (k.id) {
            "mobile" -> Tile(k.id, k.icon, "Mobile network", { s.sim && s.data && !s.airplane }, { if (!s.sim) "No SIM card" else s.carrier.ifEmpty { null } }, page = go(Settings.ACTION_NETWORK_OPERATOR_SETTINGS), press = s::toggleData)
            "wifi" -> Tile(k.id, k.icon, "Wi-Fi", { s.wifi }, { if (s.wifi) s.wifiName ?: if (s.wifiBars >= 0) "Connected" else "Not connected" else null }, page = go(Settings.ACTION_WIFI_SETTINGS), press = s::toggleWifi)
            "flashlight" -> Tile(k.id, k.icon, "Flashlight", { s.torch }, single = true, page = s::toggleTorch, press = s::toggleTorch)
            "alarm" -> Tile(k.id, k.icon, "Alarm", { s.alarm != 0L }, { s.alarm.takeIf { it != 0L }?.let { Bar.clock(c, it).let { (t, h) -> "$t $h".trim() } } }, page = go(AlarmClock.ACTION_SHOW_ALARMS), press = go(AlarmClock.ACTION_SHOW_ALARMS))
            "notifications" -> Tile(k.id, if (s.profile == "Normal") k.icon else if (s.quiet) "bell-slash-fill" else "vibrate-fill", "Notifications", second = { s.profile }, page = go(Settings.ACTION_SOUND_SETTINGS), press = s::nextProfile)
            "bluetooth" -> Tile(k.id, k.icon, "Bluetooth", { s.bluetooth }, { if (s.bluetoothUsed) "Connected" else null }, page = go(Settings.ACTION_BLUETOOTH_SETTINGS), press = s::toggleBluetooth)
            "saving" -> Tile(k.id, k.icon, "Battery saving", { s.saving }, page = go(Settings.ACTION_BATTERY_SAVER_SETTINGS), press = s::toggleSaving)
            "monitor" -> Tile(k.id, k.icon, "Device monitor", second = { "Battery ${s.level}%" }, single = true, page = go(Intent.ACTION_POWER_USAGE_SUMMARY), press = go(Intent.ACTION_POWER_USAGE_SUMMARY))
            "airplane" -> Tile(k.id, k.icon, "Airplane mode", { s.airplane }, single = true, page = go(Settings.ACTION_AIRPLANE_MODE_SETTINGS), press = s::toggleAirplane)
            "nfc" -> if (s.hasNfc) Tile(k.id, k.icon, "NFC", { s.nfc }, page = go(Settings.ACTION_NFC_SETTINGS), press = s::toggleNfc) else null
            "hotspot" -> Tile(k.id, k.icon, "Hotspot", { s.hotspot }, page = go("android.settings.TETHER_SETTINGS"), press = s::toggleHotspot)
            "location" -> Tile(k.id, k.icon, "Location", { s.location }, page = go(Settings.ACTION_LOCATION_SOURCE_SETTINGS), press = s::toggleLocation)
            else -> null
        }
        val first = Tile("settings", "qs-settings", "Settings", single = true, page = { go(Intent(c, TilesActivity::class.java)) }, press = go(Settings.ACTION_SETTINGS))
        return listOf(first) + list(c).filter { shown(c, it.id) }.mapNotNull(::one)
    }
}
