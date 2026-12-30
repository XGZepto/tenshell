package dev.tenshell.hub

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.service.notification.StatusBarNotification
import android.text.StaticLayout
import android.text.format.DateFormat
import dev.tenshell.kit.Act
import dev.tenshell.kit.Foot
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.ui.Look
import java.util.Date

/** What an app had to say, whole, with what it offers to do about it. */
class NoticePage(context: Context, private val n: StatusBarNotification, private val head: String, private val gone: () -> Unit) : ListPage(context) {
    override val name = AppTalk.label(context, n.packageName)
    override val searches get() = false
    private val own = Notices.acts(context, n)
    private fun ends(a: Act) = Act(Look.short(a.name, SMALL, 118f).toString(), a.icon) { a.run(); pages.back() }
    override fun acts() = listOf(Act("Open", "arrow-square-out", "O") { open(context, n) }) + own.map { Act(it.name, it.icon) { it.run(); pages.back() } } +
        Act("Delete", "trash", "Del", last = true) { pages.pop(); gone() }

    private val x = n.notification.extras
    private val picture = try { x.getParcelable(Notification.EXTRA_PICTURE, Bitmap::class.java) } catch (e: Exception) { null }

    private inner class Words(t: Float) : Row("words", t) {
        override val lights get() = false; override val own get() = true
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            title.paint.color = colors.text; body.paint.color = colors.text
            c.save(); c.translate(18f, y + 14f); title.draw(c); c.restore()
            Type.band.color = colors.second; c.drawText(date, 18f, y + title.height + 48f, Type.band)
            var t = y + title.height + 66f; fill.color = colors.rule; c.drawRect(18f, t, W - 18f, t + 2f, fill); t += 20f
            if (picture != null) { val h = 684f * picture.height / picture.width; Type.face(c, picture, 18f, t, 684f, h); t += h + 16f }
            c.save(); c.translate(18f, t); body.draw(c); c.restore()
        }
    }
    private val date by lazy { DateFormat.format(DateFormat.getBestDateTimePattern(resources.configuration.locales[0], "EEEEdMMMMyyyyjmm"), Date(n.postTime)).toString() }
    private fun laid(t: CharSequence, size: Float, face: android.graphics.Typeface) = StaticLayout.Builder.obtain(t, 0, t.length, Look.words(size, face, 0), 684).build()
    private val title by lazy { laid(head, 38f, Look.semibold) }
    private val body by lazy { laid(x.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n") ?: x.getCharSequence(Notification.EXTRA_TEXT) ?: "", 32f, Look.regular) }
    private val tall get() = title.height + 86f + (picture?.let { 684f * it.height / it.width + 16f } ?: 0f) + body.height + 20f

    init {
        foot.set {
            start = Foot.Start.BACK; onStart = { pages.back() }; dots = true; onDots = { pages.menu() }
            main = Act("Open", "arrow-square-out") { open(context, n) }
            left = own.getOrNull(0)?.let(::ends); right = own.getOrNull(1)?.let(::ends)
        }
        show(listOf(Words(tall)))
    }

    companion object {
        private val SMALL = Look.text(19f, Look.regular, 0)
        fun open(c: Context, n: StatusBarNotification) {
            if (!Notices.fire(c, n.notification.contentIntent)) c.packageManager.getLaunchIntentForPackage(n.packageName)?.let { c.startActivity(it, dev.tenshell.system.Go.plain()) }
            if (n.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) Notices.remove(n.key)
        }
    }
}
