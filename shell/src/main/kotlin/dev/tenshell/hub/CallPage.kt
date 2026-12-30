package dev.tenshell.hub

import android.content.Context
import android.provider.CallLog
import android.text.format.DateFormat
import android.text.format.DateUtils
import dev.tenshell.kit.Act
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Item
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import java.util.Date

/** The calls with one number. */
class CallPage(context: Context, override val name: String, private val number: String) : ListPage(context) {
    override val searches get() = false
    init {
        foot.set {
            start = Foot.Start.BACK; onStart = { pages.back() }; dots = true; onDots = { pages.menu() }
            left = Act("Text", "chat-circle-text", on = number.isNotEmpty()) { text() }
            main = Act("Call", "phone", on = number.isNotEmpty()) { HubPage.call(context, number) }
            right = Act("Contact", if (People.of(context, number) == null) "user-plus" else "user", on = number.isNotEmpty()) { SmsTalk(context, 0, listOf(number)).title() }
        }
    }
    override fun came() = load()
    private fun text() = pages.push(TalkPage(context, SmsTalk.to(context, listOf(number))))
    override fun acts() = if (number.isEmpty()) emptyList() else listOf(Act("Call", "phone", "L") { HubPage.call(context, number) }, Act("Text", "chat-circle-text", "M") { text() }, Act("Copy Number", "copy") { Notices.copy(context, number); pages.toast.say("Copied") })

    private fun load(): Unit = Desk.work.execute {
        val out = ArrayList<Row>(); val nice = People.nice(number)
        if (number.isNotEmpty() && nice != name) out += Band(nice)
        val day = DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEdMMM"); val hour = DateFormat.getTimeFormat(context)
        try {
            context.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf("_id", "type", "date", "duration", "number"), null, null, "date DESC LIMIT 500")?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(4).orEmpty(); if (n != number && !(n.isNotEmpty() && number.isNotEmpty() && android.telephony.PhoneNumberUtils.areSamePhoneNumber(n, number, "US"))) continue
                    val id = c.getLong(0); val (icon, what) = HubItems.kind(c.getInt(1)); val long = c.getLong(3); val at = Date(c.getLong(2))
                    out += Item("call$id", icon, if (c.getInt(1) == CallLog.Calls.MISSED_TYPE) HubItems.RED else HubPage.GREY, what, if (long > 0) DateUtils.formatElapsedTime(long) else DateFormat.format(day, at).toString(),
                        if (long > 0) DateFormat.format(day, at).toString() + " " + hour.format(at) else hour.format(at), ticks = false,
                        held = { listOf(Act("Delete", "trash", "Del", last = true) { fold("call$id") { Desk.work.execute { context.contentResolver.delete(CallLog.Calls.CONTENT_URI, "_id=$id", null); load() } } }) }) { HubPage.call(context, number) }
                }
            }
        } catch (e: SecurityException) {}
        post { show(out) }
    }
}
