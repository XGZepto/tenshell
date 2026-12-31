package dev.tenshell.people

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.ui.Look

/** The phone's ring tones. Pressing one plays and selects it. [now] is null for the default, "" for none. */
class TonesPage(context: Context, private var now: String?, private val got: (String?) -> Unit) : ListPage(context) {
    override val name = "Ring Tone"
    override val searches get() = false
    private var heard: Ringtone? = null
    private var tones = listOf<Pair<String, String>>(); private var own = ""
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() } } }

    override fun came() = Desk.work.execute {
        val l = ArrayList<Pair<String, String>>()
        try {
            val m = RingtoneManager(context).apply { setType(RingtoneManager.TYPE_RINGTONE) }; val c = m.cursor
            while (c.moveToNext()) l += c.getString(RingtoneManager.TITLE_COLUMN_INDEX) to m.getRingtoneUri(c.position).toString()
            own = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE)?.let { RingtoneManager.getRingtone(context, it)?.getTitle(context) }.orEmpty()
        } catch (e: Exception) {}
        val s = l.sortedBy { it.first.lowercase() }; post { tones = s; list() }
    }
    private fun list() = show(listOf(Tone("Default", own, null), Tone("None", "", ""), Band("Ring Tones")) + tones.map { Tone(it.first, "", it.second) })
    override fun left() { super.left(); heard?.stop(); heard = null }

    private fun choose(at: String?) {
        now = at; got(at); invalidate(); heard?.stop(); heard = null
        if (at != "") Desk.work.execute { val r = try { RingtoneManager.getRingtone(context, at?.let(Uri::parse) ?: Settings.System.DEFAULT_RINGTONE_URI) } catch (e: Exception) { null }; post { if (now == at && onTop) { heard = r; r?.play() } } }
    }

    private inner class Tone(override val name: String, override val about: String, val at: String?) : Row("tone $at", 88f) {
        override fun open() = choose(at)
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            val ink = if (lit) Color.WHITE else l.colors.text
            Type.name.typeface = Look.regular; Type.name.color = ink
            val t = Look.short(name, Type.name, 600f); c.drawText(t, 0, t.length, 18f, y + if (about.isEmpty()) 56f else 39f, Type.name)
            if (about.isNotEmpty()) { Type.text.color = if (lit) 0xD0FFFFFF.toInt() else l.colors.second; c.drawText(about, 18f, y + 74f, Type.text) }
            if (now == at) Look.icon(c, "check-bold", 667f, y + 43f, 40f, if (lit) Color.WHITE else Look.ACCENT)
        }
    }
}
