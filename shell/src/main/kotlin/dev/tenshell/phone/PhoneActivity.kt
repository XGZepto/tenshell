package dev.tenshell.phone

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CallLog
import android.view.KeyEvent
import dev.tenshell.hub.Attaches
import dev.tenshell.hub.People
import dev.tenshell.kit.Act
import dev.tenshell.kit.AppActivity
import dev.tenshell.kit.Held
import dev.tenshell.kit.Tab
import dev.tenshell.kit.Tabbed
import dev.tenshell.people.PeoplePane
import dev.tenshell.people.Person

/** The Phone app. */
class PhoneActivity : AppActivity() {
    private lateinit var page: PhonePage
    /** During a call, opening Phone shows the call screen unless another call is being added. */
    override fun onResume() { super.onResume(); if (Lines.front != null && !Lines.adding) Lines.show(this) }
    override fun onStop() { super.onStop(); Lines.adding = false }
    override fun first() = PhonePage(this).also { page = it }
    override fun asked(i: Intent) {
        val d = i.data
        when {
            d?.scheme == "tel" -> { if (Lines.front != null) Lines.adding = true; pages.drop(page); page.dial(Uri.decode(d.schemeSpecificPart)) }
            d?.scheme == "voicemail" -> Dial.voicemail(this)
            i.action == Intent.ACTION_DIAL -> { pages.drop(page); page.turn(PhonePage.PAD) }
            i.action == Intent.ACTION_CALL_BUTTON -> { pages.drop(page); page.turn(PhonePage.CALLS) }
            i.action == Intent.ACTION_VIEW && i.type == CallLog.Calls.CONTENT_TYPE -> { pages.drop(page); page.turn(PhonePage.CALLS) }
        }
    }
}

class PhonePage(context: Context) : Tabbed(context, listOf(CallsPane(context), PeoplePane(context), PadPane(context)), listOf(Tab("Calls", "calls"), Tab("Contacts", "user-fill"), Tab("Dial Pad", "keypad"))) {
    private val calls get() = panes[CALLS] as CallsPane
    private val pad get() = panes[PAD] as PadPane

    /** True while the call list is visible. */
    val front get() = (context as? Attaches)?.seen == true && open == CALLS
    fun missed(n: Int) = fresh(CALLS, n)
    fun dial(number: String) { turn(PAD); pad.fill(number) }
    fun typed(e: KeyEvent): Boolean { if (!pad.takes(e)) return false; turn(PAD); return pad.typed(e) }
    fun put(number: String) = calls.put(number)
    fun speed(n: Int) = calls.tileAt(n)

    /** Uses a contact's only number, or asks which one. */
    fun number(p: Person, go: (String) -> Unit) {
        val l = p.numbers.filter { it.speaks }
        if (l.size == 1) go(l[0].number) else if (l.isNotEmpty()) pages.menu.open(Held(p.name, "", l.map { n -> Act("${n.kind}  ${People.nice(n.number)}", "phone") { go(n.number) } }), emptyList())
    }

    override fun key(code: Int, e: KeyEvent): Boolean {
        // The Call key presses the selected item, or calls the dial pad number.
        if (code == KeyEvent.KEYCODE_CALL && open != PAD) { if (e.repeatCount == 0) (pane as? dev.tenshell.kit.ListPage)?.press(); return true }
        return super.key(code, e)
    }
    override fun again() { if (open == PAD) pad.clear() }

    companion object { const val CALLS = 0; const val PEOPLE = 1; const val PAD = 2 }
}
