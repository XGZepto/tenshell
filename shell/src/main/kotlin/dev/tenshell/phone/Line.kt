package dev.tenshell.phone

import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.DisconnectCause
import android.telecom.InCallService
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.text.format.DateUtils
import android.util.Log
import dev.tenshell.hub.People
import dev.tenshell.people.Book
import dev.tenshell.people.Person

/** Receives Android's call updates. */
class Line : InCallService() {
    /** Turns the screen off when the phone is at the ear. */
    private val ear by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "tenshell:ear") }

    override fun onCallAdded(c: Call) = Lines.add(this, c)
    override fun onCallRemoved(c: Call) = Lines.drop(c)
    @Deprecated("Android's word for it changes, the thing does not")
    override fun onCallAudioStateChanged(s: CallAudioState) { Lines.audio = s; Lines.told() }
    override fun onBringToForeground(pad: Boolean) = Lines.show(this)
    override fun onSilenceRinger() { Lines.silent = true; Lines.told() }
    override fun onUnbind(i: Intent): Boolean { near(false); Lines.gone(this); return super.onUnbind(i) }

    @SuppressLint("WakelockTimeout")
    fun near(on: Boolean) { if (on && !ear.isHeld) ear.acquire() else if (!on && ear.isHeld) ear.release(PowerManager.RELEASE_FLAG_WAIT_FOR_NO_PROXIMITY) }
}

/** The current calls and actions on them. */
object Lines {
    private const val TAG = "TenShellCall"
    var line: Line? = null; private set
    private val calls = ArrayList<Call>()
    /** Listeners called when calls change. */
    val heard = ArrayList<() -> Unit>()
    var audio: CallAudioState? = null
    /** True if the ringer was silenced. */
    var silent = false
    /** If true, answering ends the current call. */
    var ends = false
    /** True if the Phone was opened from a call to add another. */
    var adding = false
    /** Dial tones waiting for confirmation before they are sent. */
    var waits: Pair<Call, String>? = null; private set
    var last: Ended? = null; private set
    private val main = Handler(Looper.getMainLooper())

    /** A call that just ended, shown briefly. */
    class Ended(val text: String, val who: Who, val length: Long)

    class Who(val name: String, val number: String, val kind: String, val person: Person?) { val title get() = name.ifEmpty { People.nice(number) }.ifEmpty { "Unknown Number" }; val nice get() = People.nice(number) }

    private val watch = object : Call.Callback() {
        override fun onStateChanged(c: Call, s: Int) { state(c, s) }
        override fun onDetailsChanged(c: Call, d: Call.Details) = told()
        override fun onParentChanged(c: Call, p: Call?) = told()
        override fun onChildrenChanged(c: Call, l: List<Call>) = told()
        override fun onConferenceableCallsChanged(c: Call, l: List<Call>) = told()
        override fun onPostDialWait(c: Call, rest: String) { waits = if (rest.isEmpty()) null else c to rest; told() }
    }
    private val rang = HashSet<Call>(); private val spoke = HashSet<Call>()

    private val Call.now get() = details.state
    private fun Call.rings() = now == Call.STATE_RINGING || now == Call.STATE_SIMULATED_RINGING
    private fun Call.over() = now == Call.STATE_DISCONNECTED
    private fun order(c: Call) = when (c.now) { Call.STATE_SELECT_PHONE_ACCOUNT -> 0; Call.STATE_ACTIVE, Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_PULLING_CALL, Call.STATE_NEW -> 1; else -> 2 }

    val ringing get() = calls.firstOrNull { it.rings() }
    private val live get() = calls.filter { it.parent == null && !it.rings() && !it.over() }.sortedBy(::order)
    val front get() = live.firstOrNull()
    val other get() = live.getOrNull(1)
    val any get() = ringing != null || front != null
    /** True while the current call is hanging up. */
    val ending get() = front?.now == Call.STATE_DISCONNECTING
    val held get() = front?.now == Call.STATE_HOLDING
    val talking get() = front?.now == Call.STATE_ACTIVE
    val since get() = front?.takeIf { talking || held }?.details?.connectTimeMillis ?: 0L
    val muted get() = audio?.isMuted == true
    val route get() = audio?.route ?: CallAudioState.ROUTE_EARPIECE
    val routes get() = audio?.supportedRouteMask ?: 0
    fun members(c: Call?): List<Call> = c?.children.orEmpty()

    fun add(l: Line, c: Call) {
        line = l; calls += c; c.registerCallback(watch, main)
        if (c.rings()) { rang += c; silent = false; ends = false }
        adding = false; last = null
        if (c.parent == null) show(l)
        told()
    }
    fun drop(c: Call) { c.unregisterCallback(watch); calls -= c; rang -= c; spoke -= c; if (waits?.first == c) waits = null; told() }
    fun gone(l: Line) { if (line === l) { calls.toList().forEach(::drop); line = null; audio = null; adding = false; told() } }

    private fun state(c: Call, s: Int) {
        if (s == Call.STATE_ACTIVE) { spoke += c; if (rang.remove(c) && ends) { ends = false; calls.filter { it !== c && it.parent == null && !it.rings() && !it.over() }.forEach { it.disconnect() } } }
        // A call that was only placed, and did not ring here, may show why it ended.
        if (s == Call.STATE_DISCONNECTED && c !in rang && c.parent == null) {
            val why = c.details.disconnectCause; val t = c.details.connectTimeMillis
            val text = when (why?.code) {
                DisconnectCause.BUSY -> "Busy"
                DisconnectCause.ERROR, DisconnectCause.RESTRICTED, DisconnectCause.CONNECTION_MANAGER_NOT_SUPPORTED -> why.label?.toString()?.ifEmpty { null } ?: "Call Failed"
                else -> "Call Ended"
            }
            val e = Ended(text, who(c), if (c in spoke && t > 0) (System.currentTimeMillis() - t) / 1000 else -1); last = e
            main.postDelayed({ if (last === e) { last = null; told() } }, if (text == "Call Ended") 1000 else 3000)
        }
        told()
    }

    fun told() {
        line?.near(front != null && ringing == null && route == CallAudioState.ROUTE_EARPIECE && front?.now != Call.STATE_HOLDING)
        heard.toList().forEach { it() }
    }

    fun show(c: Context) { try { c.startActivity(Intent(c, CallActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS).toBundle()) } catch (e: Exception) { Log.w(TAG, "show", e) } }

    fun who(c: Call): Who {
        val d = c.details
        if (d.hasProperty(Call.Details.PROPERTY_CONFERENCE)) return Who("Conference Call", "", c.children.joinToString(", ") { who(it).title }, null)
        if (d.handlePresentation == TelecomManager.PRESENTATION_RESTRICTED) return Who("Private Number", "", "", null)
        val n = d.handle?.schemeSpecificPart.orEmpty(); val ctx = line ?: return Who("", n, "", null)
        val p = Book.of(ctx).of(n)
        val name = p?.name ?: d.contactDisplayName?.ifEmpty { null } ?: d.callerDisplayName?.takeIf { it.isNotEmpty() && d.callerDisplayNamePresentation == TelecomManager.PRESENTATION_ALLOWED }.orEmpty()
        return Who(name, n, p?.numbers?.firstOrNull { Book.same(it.number, n) }?.kind.orEmpty(), p)
    }

    /** 0:05, 12:30, 1:02:03. */
    fun time(s: Long): String = DateUtils.formatElapsedTime(s).let { if (it.length == 5 && it[0] == '0') it.drop(1) else it }

    // ---- Call actions

    fun answer() { ringing?.answer(VideoProfile.STATE_AUDIO_ONLY) }
    fun decline() { ringing?.reject(false, null) }
    fun quiet() { silent = true; line?.getSystemService(TelecomManager::class.java)?.let { try { it.silenceRinger() } catch (e: SecurityException) { Log.w(TAG, "silence", e) } }; told() }
    fun end() { front?.disconnect() }
    fun mute(on: Boolean) { line?.setMuted(on) }
    @Suppress("DEPRECATION") fun through(route: Int) { line?.setAudioRoute(route) }
    fun can(c: Call?, what: Int) = c?.details?.can(what) == true
    fun hold() {
        val a = front ?: return; val b = other
        if (b != null && a.now != b.now) { if (b.now == Call.STATE_HOLDING) b.unhold() else a.unhold() }
        else if (held) a.unhold() else a.hold()
    }
    fun merge() {
        val a = front ?: return
        a.conferenceableCalls.firstOrNull()?.let { a.conference(it); return }
        if (can(a, Call.Details.CAPABILITY_MERGE_CONFERENCE)) a.mergeConference()
    }
    val merges get() = front?.let { it.conferenceableCalls.isNotEmpty() || can(it, Call.Details.CAPABILITY_MERGE_CONFERENCE) } == true
    fun tone(c: Char) { front?.playDtmfTone(c) }
    fun hush() { front?.stopDtmfTone() }
    fun goOn(yes: Boolean) { waits?.first?.postDialContinue(yes); waits = null; told() }

    /** True while Android asks which SIM to use. */
    val choosing get() = front?.takeIf { it.now == Call.STATE_SELECT_PHONE_ACCOUNT }
    fun accounts(): List<Pair<PhoneAccountHandle, String>> {
        val t = line?.getSystemService(TelecomManager::class.java) ?: return emptyList()
        val l = choosing?.details?.let { it.intentExtras?.getParcelableArrayList(Call.AVAILABLE_PHONE_ACCOUNTS, PhoneAccountHandle::class.java) ?: it.extras?.getParcelableArrayList(Call.AVAILABLE_PHONE_ACCOUNTS, PhoneAccountHandle::class.java) }
            ?: try { t.callCapablePhoneAccounts } catch (e: SecurityException) { emptyList() }
        return l.map { it to (t.getPhoneAccount(it)?.label?.toString() ?: "SIM") }
    }
    fun with(h: PhoneAccountHandle) { choosing?.phoneAccountSelected(h, false) }
    fun picture(c: Context, p: Person) = try { android.provider.ContactsContract.Contacts.openContactPhotoInputStream(c.contentResolver, Book.uri(p.id), true)?.use { android.graphics.BitmapFactory.decodeStream(it) } } catch (e: Exception) { null }
}
