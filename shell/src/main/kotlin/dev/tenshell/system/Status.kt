package dev.tenshell.system

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.database.ContentObserver
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.TetheringManager
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.telephony.ServiceState
import android.telephony.SignalStrength
import android.telephony.TelephonyCallback
import android.telephony.TelephonyDisplayInfo
import android.telephony.TelephonyManager
import android.util.Log
import java.lang.reflect.Proxy

/** Phone state for the status bar and switches. [changed] is called on the main thread. */
@SuppressLint("MissingPermission")
class Status(private val context: Context, private val changed: () -> Unit) {
    var level = 100; private set
    var charging = false; private set
    var wifi = false; private set
    /** The name of the connected network. Android counts reading it as location use, so it is read only when shown, once per network. */
    val wifiName: String?
        get() {
            if (wifiBars >= 0 && !named) { named = true; safely("wifi name") { @Suppress("DEPRECATION") name = wifis.connectionInfo.ssid?.trim('"')?.takeIf { it != WifiManager.UNKNOWN_SSID } } }
            return name
        }
    private var name: String? = null
    private var named = false
    /** 0 to 4 while connected to a network, else -1. */
    var wifiBars = -1; private set
    var sim = false; private set
    var bars = 0; private set
    var service = false; private set
    var carrier = ""; private set
    var dataType = ""; private set
    var data = false; private set
    var bluetooth = false; private set
    var bluetoothUsed = false; private set
    var alarm = 0L; private set
    var ringer = AudioManager.RINGER_MODE_NORMAL; private set
    var quiet = false; private set
    var saving = false; private set
    var airplane = false; private set
    var hotspot = false; private set
    var location = false; private set
    var torch = false; private set
    var nfc = false; private set
    var hasNfc = false; private set
    /** Automatic brightness, and whether the phone has it. */
    var auto = false; private set
    val hasAuto = context.resources.run { getIdentifier("config_automatic_brightness_available", "bool", "android").let { it != 0 && getBoolean(it) } }
    /** How many of camera and microphone are in use. */
    var watched = 0; private set
    /** True while Android shows its location dot. */
    var located = false; private set

    private val main = Handler(Looper.getMainLooper())
    private val wifis = context.getSystemService(WifiManager::class.java)
    private val nets = context.getSystemService(ConnectivityManager::class.java)
    private val phone = context.getSystemService(TelephonyManager::class.java)
    private val blue = context.getSystemService(BluetoothManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notes = context.getSystemService(NotificationManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val places = context.getSystemService(LocationManager::class.java)
    private val cameras = context.getSystemService(CameraManager::class.java)
    private val tether = context.getSystemService(TetheringManager::class.java)
    private var light: String? = null

    private val news = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_BATTERY_CHANGED) {
                level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
                changed()
            } else read()
        }
    }
    private val settings = object : ContentObserver(main) { override fun onChange(self: Boolean) = read() }

    private val net = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(n: Network) { named = false; name = null }
        override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) {
            val info = c.transportInfo as? WifiInfo ?: return
            wifiBars = (wifis.calculateSignalLevel(info.rssi) * 4 / wifis.maxSignalLevel.coerceAtLeast(1)).coerceIn(0, 4)
            changed()
        }
        override fun onLost(n: Network) { named = false; name = null; wifiBars = -1; changed() }
    }

    private inner class Cell : TelephonyCallback(), TelephonyCallback.SignalStrengthsListener, TelephonyCallback.ServiceStateListener, TelephonyCallback.DisplayInfoListener {
        override fun onSignalStrengthsChanged(s: SignalStrength) { bars = s.level.coerceIn(0, 4); changed() }
        override fun onServiceStateChanged(s: ServiceState) { service = s.state == ServiceState.STATE_IN_SERVICE; read() }
        override fun onDisplayInfoChanged(d: TelephonyDisplayInfo) {
            dataType = when {
                d.overrideNetworkType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_NSA || d.overrideNetworkType == TelephonyDisplayInfo.OVERRIDE_NETWORK_TYPE_NR_ADVANCED -> "5G"
                else -> when (d.networkType) {
                    TelephonyManager.NETWORK_TYPE_NR -> "5G"
                    TelephonyManager.NETWORK_TYPE_LTE -> "LTE"
                    TelephonyManager.NETWORK_TYPE_HSPAP, TelephonyManager.NETWORK_TYPE_HSPA, TelephonyManager.NETWORK_TYPE_HSDPA, TelephonyManager.NETWORK_TYPE_HSUPA -> "H+"
                    TelephonyManager.NETWORK_TYPE_UMTS -> "3G"
                    TelephonyManager.NETWORK_TYPE_EDGE -> "E"
                    TelephonyManager.NETWORK_TYPE_GPRS -> "G"
                    else -> ""
                }
            }
            changed()
        }
    }
    private val cell = Cell()

    private val torches = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, on: Boolean) { if (id == light) { torch = on; changed() } }
    }

    private val ops = context.getSystemService(AppOpsManager::class.java)
    private val using = HashSet<String>()
    private val uses = AppOpsManager.OnOpActiveChangedListener { op, uid, pkg, active ->
        main.post {
            if (op in PLACES) { if (!active) { main.removeCallbacks(unplaced); main.postDelayed(unplaced, LINGER) } else if (shows(op, uid, pkg)) place(); return@post }
            val k = "$op $uid $pkg"; if (active) using += k else using -= k
            val now = using.map { it.substringBefore(' ').replace("phone_call_microphone", "record_audio") }.toSet().size
            if (watched != now) { watched = now; changed() }
        }
    }
    private val unplaced = Runnable { located = false; changed() }
    private fun place() { main.removeCallbacks(unplaced); if (!located) { located = true; changed() } }

    /** Android shows the dot for high power use, and for other use by a foreground app that is not part of the system. */
    private fun shows(op: String, uid: Int, pkg: String): Boolean {
        if (op != AppOpsManager.OPSTR_FINE_LOCATION) return true
        val packs = context.packageManager
        val system = runCatching { packs.getApplicationInfo(pkg, 0).flags and ApplicationInfo.FLAG_SYSTEM != 0 && packs.getLaunchIntentForPackage(pkg) == null }.getOrDefault(true)
        return !system && (runCatching { ActivityManager::class.java.getMethod("getUidImportance", Int::class.java).invoke(context.getSystemService(ActivityManager::class.java), uid) as Int }.getOrDefault(0)) <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
    }

    /** Single reads of the location, which are not reported as active use. */
    private fun watchReads() {
        val kind = Class.forName("android.app.AppOpsManager\$OnOpNotedListener")
        val told = Proxy.newProxyInstance(kind.classLoader, arrayOf(kind)) { me, m, a ->
            when (m.name) {
                "onOpNoted" -> {
                    val op = a[0].let { if (it is Int) if (it == 1) AppOpsManager.OPSTR_FINE_LOCATION else "" else "$it" }; val uid = a[1] as Int; val pkg = "${a[2]}"
                    main.post { if (op == AppOpsManager.OPSTR_FINE_LOCATION && shows(op, uid, pkg)) { place(); main.postDelayed(unplaced, LINGER) } }; null
                }
                "hashCode" -> System.identityHashCode(me); "equals" -> me === a[0]; "toString" -> "reads"; else -> null
            }
        }
        val start = ops.javaClass.methods.filter { it.name == "startWatchingNoted" }.minBy { it.parameterCount }
        if (start.parameterTypes[0] == IntArray::class.java) start.invoke(ops, intArrayOf(1), told) else start.invoke(ops, arrayOf(AppOpsManager.OPSTR_FINE_LOCATION), told)
    }

    init {
        val f = IntentFilter().apply {
            for (a in listOf(Intent.ACTION_BATTERY_CHANGED, WifiManager.WIFI_STATE_CHANGED_ACTION, "android.net.wifi.WIFI_AP_STATE_CHANGED",
                "android.bluetooth.adapter.action.STATE_CHANGED", "android.bluetooth.adapter.action.CONNECTION_STATE_CHANGED",
                AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED, AudioManager.RINGER_MODE_CHANGED_ACTION, NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED,
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED, Intent.ACTION_AIRPLANE_MODE_CHANGED, LocationManager.MODE_CHANGED_ACTION,
                NfcAdapter.ACTION_ADAPTER_STATE_CHANGED, "android.intent.action.SIM_STATE_CHANGED", Intent.ACTION_USER_UNLOCKED)) addAction(a)
        }
        context.registerReceiver(news, f, Context.RECEIVER_EXPORTED)
        for (k in listOf("mobile_data", Settings.Global.AIRPLANE_MODE_ON)) context.contentResolver.registerContentObserver(Settings.Global.getUriFor(k), false, settings)
        context.contentResolver.registerContentObserver(Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE), false, settings)
        safely("wifi") { nets.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), net, main) }
        safely("cell") { phone.registerTelephonyCallback(TelephonyManager.INCLUDE_LOCATION_DATA_NONE, context.mainExecutor, cell) }
        safely("torch") {
            light = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            cameras.registerTorchCallback(torches, main)
        }
        safely("ops") { ops.startWatchingActive(arrayOf(AppOpsManager.OPSTR_CAMERA, AppOpsManager.OPSTR_RECORD_AUDIO, AppOpsManager.OPSTR_PHONE_CALL_MICROPHONE) + PLACES, context.mainExecutor, uses) }
        safely("location reads") { watchReads() }
        read()
    }

    fun close() {
        safely("ops") { ops.stopWatchingActive(uses) }
        context.unregisterReceiver(news); context.contentResolver.unregisterContentObserver(settings)
        safely("wifi") { nets.unregisterNetworkCallback(net) }
        safely("cell") { phone.unregisterTelephonyCallback(cell) }
        safely("torch") { cameras.unregisterTorchCallback(torches) }
    }

    fun read() {
        safely("wifi") { wifi = wifis.isWifiEnabled; hotspot = ask(wifis, "getWifiApState") == 13; if (!wifi) { wifiBars = -1; name = null } }
        safely("sim") { sim = phone.simState == TelephonyManager.SIM_STATE_READY; carrier = phone.networkOperatorName.orEmpty(); data = phone.isDataEnabled }
        safely("bluetooth") {
            val a = blue.adapter
            bluetooth = a?.isEnabled == true
            bluetoothUsed = a != null && ask(a, "getConnectionState") == BluetoothProfile.STATE_CONNECTED
        }
        safely("alarm") { alarm = context.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime ?: 0L }
        ringer = audio.ringerModeInternal
        quiet = notes.currentInterruptionFilter.let { it != NotificationManager.INTERRUPTION_FILTER_ALL && it != NotificationManager.INTERRUPTION_FILTER_UNKNOWN }
        saving = power.isPowerSaveMode
        airplane = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0
        location = places.isLocationEnabled
        auto = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        safely("nfc") { val a = NfcAdapter.getDefaultAdapter(context); hasNfc = a != null; nfc = a?.isEnabled == true }
        changed()
    }

    // ---- Switches, shown state updates when the phone reports the change

    private fun set(what: String, act: () -> Unit) = AppLift.work.execute { safely(what, act); main.postDelayed({ read() }, 150) }

    fun toggleWifi() = set("wifi") { wifis.setWifiEnabled(!wifi) }
    fun toggleData() = set("data") { phone.setDataEnabledForReason(TelephonyManager.DATA_ENABLED_REASON_USER, !data) }
    fun toggleBluetooth() = set("bluetooth") { blue.adapter?.let { if (bluetooth) it.disable() else it.enable() } }
    fun toggleTorch() = set("torch") { light?.let { cameras.setTorchMode(it, !torch) } }
    fun toggleSaving() = set("saving") { power.setPowerSaveModeEnabled(!saving) }
    fun toggleAuto() = set("auto") { Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, if (auto) Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL else Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) }
    fun toggleLocation() = set("location") { LocationManager::class.java.getMethod("setLocationEnabledForUser", Boolean::class.java, android.os.UserHandle::class.java).invoke(places, !location, Process.myUserHandle()) }
    fun toggleNfc() = set("nfc") { NfcAdapter.getDefaultAdapter(context)?.let { if (nfc) it.disable() else it.enable() } }
    fun toggleHotspot() = set("hotspot") {
        if (hotspot) TetheringManager::class.java.getMethod("stopTethering", Int::class.java).invoke(tether, TetheringManager.TETHERING_WIFI)
        else tether.startTethering(TetheringManager.TetheringRequest.Builder(TetheringManager.TETHERING_WIFI).build(), context.mainExecutor, object : TetheringManager.StartTetheringCallback {
            override fun onTetheringFailed(error: Int) { Log.w(TAG, "hotspot: $error"); read() }
        })
    }

    /** We can't send the airplane mode broadcast, so switch each radio directly. Bluetooth follows the setting. */
    fun toggleAirplane() = set("airplane") {
        val on = !airplane; val r = context.contentResolver
        Settings.Global.putInt(r, Settings.Global.AIRPLANE_MODE_ON, if (on) 1 else 0)
        if (on) {
            Settings.Global.putInt(r, "tenshell_wifi_was_on", if (wifi) 1 else 0)
            wifis.setWifiEnabled(false); phone.requestRadioPowerOffForReason(TelephonyManager.RADIO_POWER_REASON_USER)
        } else {
            phone.clearRadioPowerOffForReason(TelephonyManager.RADIO_POWER_REASON_USER)
            if (Settings.Global.getInt(r, "tenshell_wifi_was_on", 1) != 0) wifis.setWifiEnabled(true)
        }
    }

    val profile get() = when { quiet -> "All Alerts Off"; ringer == AudioManager.RINGER_MODE_VIBRATE -> "Vibrate Only"; ringer == AudioManager.RINGER_MODE_SILENT -> "Silent"; else -> "Normal" }

    /** Cycles through Normal, Vibrate Only and All Alerts Off. */
    fun nextProfile() {
        val was = profile
        set("profile") {
            when (was) {
                "Normal" -> audio.ringerModeInternal = AudioManager.RINGER_MODE_VIBRATE
                "Vibrate Only", "Silent" -> notes.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
                else -> { notes.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL); loud() }
            }
        }
    }

    /** Android restores the old ringer mode shortly after quiet ends, so keep setting normal until it stays. */
    private fun loud() {
        var still = 0
        for (i in 0 until 40) {
            if (audio.ringerModeInternal != AudioManager.RINGER_MODE_NORMAL) { audio.ringerModeInternal = AudioManager.RINGER_MODE_NORMAL; still = 0 } else if (++still >= 10) return
            Thread.sleep(25)
        }
    }

    /** Perceived brightness, 0 to 1, converted with Android's own curve. */
    var brightness: Float
        get() = eye((Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) - 1) / 254f)
        set(v) { val first = wanted == null; wanted = v; if (first) AppLift.work.execute { val w = wanted; wanted = null; if (w != null) safely("brightness") {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, (light(w) * 254 + 1).toInt())
        } } }
    @Volatile private var wanted: Float? = null

    /** Calls hidden methods by name. */
    private fun ask(on: Any, what: String): Any? = on.javaClass.getMethod(what).invoke(on)

    private inline fun safely(what: String, act: () -> Unit) { try { act() } catch (e: Exception) { Log.w(TAG, "status $what: $e") } }

    companion object {
        private val PLACES = arrayOf(AppOpsManager.OPSTR_FINE_LOCATION, AppOpsManager.OPSTR_MONITOR_HIGH_POWER_LOCATION)
        private const val LINGER = 10_000L
        /** Converts between slider and light level, using a square curve when dark and exponential above. */
        fun light(v: Float) = (if (v <= .5f) (v / .5f) * (v / .5f) else kotlin.math.exp((v - .55991073f) / .17883277f) + .28466892f) / 12f
        fun eye(l: Float): Float { val x = l * 12f; return (if (x <= 1f) kotlin.math.sqrt(x) * .5f else .17883277f * kotlin.math.ln(x - .28466892f) + .55991073f).coerceIn(0f, 1f) }
    }
}
