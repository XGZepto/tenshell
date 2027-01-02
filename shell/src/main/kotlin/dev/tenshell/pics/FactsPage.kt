package dev.tenshell.pics

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.text.format.DateUtils
import android.text.format.Formatter
import dev.tenshell.kit.Act
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Foot
import dev.tenshell.kit.FormPage
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.mail.Named
import dev.tenshell.system.Go
import dev.tenshell.ui.Look
import kotlin.math.roundToInt

/** A picture's or video's properties. */
class FactsPage(context: Context, private var s: Shot) : ListPage(context) {
    override val name = if (s.film) "Video Properties" else "Properties"
    override val searches get() = false
    private var more = listOf<Row>()
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; if (s.ours) middle = Act("Rename", "pencil-simple") { rename() } }; list(); read() }
    private fun list() = show(listOfNotNull(
        Fact("Name", s.name), if (s.time > 0) Fact("Date", DateUtils.formatDateTime(context, s.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY)) else null,
        if (s.long > 0) Fact("Length", DateUtils.formatElapsedTime(s.long / 1000)) else null, if (s.w > 0) Fact("Dimensions", "${s.w} x ${s.h}") else null, if (s.size > 0) Fact("Size", Formatter.formatFileSize(context, s.size)) else null,
        Fact("Type", s.type), if (s.folder.isNotEmpty()) Fact("Folder", s.folder.trimEnd('/')) else null) + more)
    /** Reads what the camera wrote into the picture. */
    private fun read() { if (!s.film) Desk.work.execute {
        val out = ArrayList<Row>()
        try { context.contentResolver.openInputStream(s.uri)?.use { i ->
            val x = ExifInterface(i); val model = x.getAttribute(ExifInterface.TAG_MODEL)?.trim(); if (!model.isNullOrEmpty()) out += Fact("Camera", model)
            val f = x.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0); val t = x.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0); val iso = x.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0)
            listOfNotNull(if (f > 0) "f/${(f * 10).roundToInt() / 10.0}" else null, if (t > 0) (if (t >= .5) "${(t * 10).roundToInt() / 10.0} s" else "1/${(1 / t).roundToInt()} s") else null, if (iso > 0) "ISO $iso" else null).takeIf { it.isNotEmpty() }?.let { out += Fact("Exposure", it.joinToString(", ")) }
            val at = FloatArray(2); if (x.getLatLong(at)) out += Fact("Location", "View in Maps") { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${at[0]},${at[1]}")), Go.plain()) } catch (e: Exception) { pages.toast.say("No maps app") } }
        } } catch (e: Exception) {}
        post { more = out; list() }
    } }
    private fun rename() { val end = s.name.substringAfterLast('.', ""); pages.push(NamePage(context, "Rename", "Enter file name", s.name.substringBeforeLast('.')) { n, p -> val full = if (end.isEmpty()) n else "$n.$end"; Media.name(context, s, full) { ok -> if (ok) { s = s.copy(name = full); list() } else pages.toast.say("This file can't be renamed") }; p.pages.pop() }) }

    private class Fact(private val what: String, private val words: String, private val go: (() -> Unit)? = null) : Row("f $what", 92f) {
        override fun open() { go?.invoke() }
        override val name get() = what
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            Type.text.color = if (lit) 0xD0FFFFFF.toInt() else l.colors.second; c.drawText(what, 20f, y + 32f, small.apply { color = Type.text.color })
            Type.name.typeface = Look.regular; Type.name.color = if (lit) Color.WHITE else if (go != null) Look.ACCENT else l.colors.text; val t = Look.short(words, Type.name, 680f); c.drawText(t, 0, t.length, 20f, y + 74f, Type.name)
        }
        private companion object { val small = Look.text(24f, Look.regular, 0) }
    }
}

/** Asks for a name. */
class NamePage(context: Context, override val name: String, label: String, start: String, private val got: (String, NamePage) -> Unit) : FormPage(context) {
    private val words = Named(context, label, start) { invalidate() }
    private val begin = start
    override val ready get() = words.words.isNotEmpty() && words.words.none { it in "/\\:*?\"<>|" } && !words.words.startsWith(".")
    override val changed get() = words.words != begin
    override fun save() = got(words.words, this)
    init { words.done = { if (ready) save() }; parts += words; arrange() }
    override fun came() { super.came(); words.field.requestFocus() }
}
