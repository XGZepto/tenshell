package dev.tenshell.pics

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import android.text.format.DateUtils
import android.view.KeyEvent
import dev.tenshell.kit.Act
import dev.tenshell.kit.Band
import dev.tenshell.kit.Desk
import dev.tenshell.kit.Entry
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Held
import dev.tenshell.kit.ListPage
import dev.tenshell.kit.Row
import dev.tenshell.kit.Type
import dev.tenshell.system.Go
import dev.tenshell.ui.Look
import java.text.SimpleDateFormat
import java.util.Date

/** A page with a grid of pictures: four in a row, or albums with two in a row. */
abstract class GridPage(context: Context) : ListPage(context) {
    override val searches get() = false
    override val empty get() = if (Media.ready) none else ""
    protected open val none = "No pictures or videos"
    private val hear = { fresh() }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); Media.hear(context, hear); if (Media.ready) fresh() }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); Media.unhear(hear) }
    /** Shows the rows again after a change. */
    abstract fun fresh()
    /** The pictures on the page, in order. */
    abstract fun shots(): List<Shot>
    abstract fun open(s: Shot)
    open fun held(s: Shot): List<Act> = Deeds.of(this, s) + Act("Select More", "list-checks") { selectMore(s.key) }

    protected fun months(l: List<Shot>): List<Row> = l.groupBy { MONTH.format(Date(it.time)) }.flatMap { (m, of) -> listOf<Row>(Band(m)) + lines(of, m) }
    protected fun lines(l: List<Shot>, under: String = ""): List<Row> = l.chunked(4).mapIndexed { n, of -> Line("$under $n", of) }

    private val byKey get() = shots().associateBy { it.key }
    override fun picked(keys: Set<String>): List<Act> { val l = byKey.let { m -> keys.mapNotNull(m::get) }; return Deeds.several(this, l) }

    // Letters act on the focused picture first, as in its menu.
    override fun letter(code: Int, e: KeyEvent): Boolean {
        val ch = if (code == KeyEvent.KEYCODE_DEL) "Del" else e.unicodeChar.toChar().uppercase()
        val a = (if (selecting) chosen() else if (at == On.LIST) litActs() else null)?.acts?.firstOrNull { it.letter == ch && it.on } ?: return super.letter(code, e)
        a.run(); return true
    }

    /** Four pictures beside each other. The key is the place, so the focus stays there when a picture leaves. */
    private inner class Line(key: String, val of: List<Shot>) : Row(key, CELL + GAP) {
        override val own get() = true
        override val whole get() = false
        override val start get() = 0
        override val grid get() = true
        override val keys = of.map { it.key }
        override val cells = of.map { s -> Act(s.name, held = { held(s).takeIf { it.isNotEmpty() }?.let { Held(s.name, if (s.time > 0) DateUtils.formatDateTime(context, s.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME) else "", it) } }) { if (selecting) tick(s.key) else open(s) } }
        override fun cellAt(x: Float) = cells.getOrNull((x / (CELL + GAP)).toInt())
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) { for ((n, s) in of.withIndex()) tile(c, s, n * (CELL + GAP), y, cells[n]) }
    }

    private fun tile(c: Canvas, s: Shot, x: Float, y: Float, a: Act) {
        val b = Thumbs.of(context, s) { invalidate() }
        fill.color = if (colors.bright) 0xFFE6E6E6.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(x, y, x + CELL, y + CELL, fill)
        if (b != null) Type.face(c, b, x, y, CELL)
        if (s.film) {
            fill.color = 0x66000000; c.drawRect(x, y + CELL - 36f, x + CELL, y + CELL, fill)
            Look.icon(c, "play-fill", x + 22f, y + CELL - 18f, 24f, Color.WHITE); c.drawText(DateUtils.formatElapsedTime(s.long / 1000), x + CELL - 10f, y + CELL - 10f, long)
        }
        if (s.star) Look.icon(c, "star-fill", x + CELL - 20f, y + 20f, 26f, Color.WHITE)
        val on = ticked(s.key)
        if (ticking && !on) { fill.color = Look.fade(colors.surface, .3f); c.drawRect(x, y, x + CELL, y + CELL, fill) }
        if (pressedCell === a) { fill.color = 0x40000000; c.drawRect(x, y, x + CELL, y + CELL, fill) }
        if (on) { frame(c, x, y, CELL, CELL, Look.ACCENT); fill.color = Look.ACCENT; c.drawRect(x, y, x + 40f, y + 40f, fill); Look.icon(c, "check-bold", x + 20f, y + 20f, 26f, Color.WHITE) }
        if (lights(a)) frame(c, x, y, CELL, CELL, if (on) Color.WHITE else Look.ACCENT)
    }
    protected fun frame(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) {
        fill.style = Paint.Style.STROKE; fill.strokeWidth = 6f; fill.color = color; c.drawRect(x + 3f, y + 3f, x + w - 3f, y + h - 3f, fill); fill.style = Paint.Style.FILL
    }

    /** Two albums beside each other, each with up to four of its pictures and a name bar. */
    protected inner class Shelf(private val of: List<Album>, private val go: (Album) -> Unit, private val acts: (Album) -> List<Act>) : Row("a${of[0].id}", TALL + GAP) {
        override val own get() = true
        override val whole get() = false
        override val start get() = 0
        override val cells = of.map { a -> Act(a.name, held = { acts(a).takeIf { it.isNotEmpty() }?.let { Held(a.name, a.counts, it) } }) { go(a) } }
        override fun cellAt(x: Float) = cells.getOrNull((x / (WIDE + GAP)).toInt())
        override fun draw(c: Canvas, l: ListPage, y: Float, lit: Boolean) {
            for ((n, a) in of.withIndex()) {
                val x = n * (WIDE + GAP); fill.color = if (colors.bright) 0xFFE6E6E6.toInt() else 0xFF1E1E1E.toInt(); c.drawRect(x, y, x + WIDE, y + TALL, fill)
                if (a.shots.size < 4) a.shots.firstOrNull()?.let { s -> Thumbs.of(context, s) { invalidate() }?.let { Type.face(c, it, x, y, WIDE, TALL) } }
                else for (k in 0..3) Thumbs.of(context, a.shots[k]) { invalidate() }?.let { Type.face(c, it, x + (k % 2) * (WIDE + 2f) / 2, y + (k / 2) * (TALL + 2f) / 2, (WIDE - 2f) / 2, (TALL - 2f) / 2) }
                fill.color = 0x99000000.toInt(); c.drawRect(x, y + TALL - 76f, x + WIDE, y + TALL, fill)
                val t = Look.short(a.name, album, WIDE - 28f); c.drawText(t, 0, t.length, x + 14f, y + TALL - 42f, album); c.drawText(a.counts, x + 14f, y + TALL - 14f, counts)
                if (pressedCell === cells[n]) { fill.color = 0x40000000; c.drawRect(x, y, x + WIDE, y + TALL, fill) }
                if (lights(cells[n])) frame(c, x, y, WIDE, TALL, Look.ACCENT)
            }
        }
    }
    protected fun shelves(l: List<Album>, acts: (Album) -> List<Act> = { emptyList() }, go: (Album) -> Unit): List<Row> = l.chunked(2).map { Shelf(it, go, acts) }

    protected companion object {
        const val GAP = 4f; const val CELL = 177f; const val WIDE = 358f; const val TALL = 274f
        private val MONTH = SimpleDateFormat("LLLL yyyy", java.util.Locale.getDefault())
        private val long = Look.text(22f, Look.regular, Color.WHITE, Paint.Align.RIGHT)
        private val album = Look.text(30f, Look.regular, Color.WHITE); private val counts = Look.text(22f, Look.regular, 0xFFC8C8C8.toInt())
    }
}

/** What can be done with pictures. */
internal object Deeds {
    fun send(l: List<Shot>): Intent {
        val type = if (l.map { it.type }.distinct().size == 1) l[0].type else if (l.none { it.film }) "image/*" else if (l.all { it.film }) "video/*" else "*/*"
        val i = if (l.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, l[0].uri) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(l.map { it.uri }))
        return i.setType(type).lend(l.map { it.uri })
    }
    private fun Intent.lend(l: List<Uri>) = apply { clipData = ClipData.newRawUri(null, l[0]).also { d -> l.drop(1).forEach { d.addItem(ClipData.Item(it)) } }; addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    private fun go(p: dev.tenshell.kit.Page, i: Intent) { try { p.context.startActivity(i, Go.plain()) } catch (e: Exception) { p.pages.toast.say("No app can do this") } }

    fun share(p: dev.tenshell.kit.Page, l: List<Shot>) { if (l.size > 200) p.pages.toast.say("Select up to 200 items") else go(p, Intent.createChooser(send(l), null)) }
    fun edit(p: dev.tenshell.kit.Page, s: Shot) = go(p, Intent(Intent.ACTION_EDIT).setDataAndType(s.uri, s.type).lend(listOf(s.uri)).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
    fun camera(p: dev.tenshell.kit.Page) = go(p, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    fun star(p: dev.tenshell.kit.Page, l: List<Shot>) { val on = l.any { !it.star }; Media.star(p.context, l, on) { ok -> p.pages.toast.say(if (!ok) "Not changed" else if (on) "Added to Favorites" else "Removed from Favorites") } }
    fun turn(p: dev.tenshell.kit.Page, s: Shot) = Media.turn(p.context, s) { ok -> if (!ok) p.pages.toast.say("This picture can't be rotated") }
    private fun what(l: List<Shot>) = if (l.size > 1) "${l.size} Items" else if (l[0].film) "Video" else "Picture"
    fun delete(p: dev.tenshell.kit.Page, l: List<Shot>) {
        if (l.isNotEmpty()) p.pages.dialog.ask("Delete ${what(l)}?", "Recently Deleted keeps ${if (l.size > 1) "them" else "it"} for 30 days.", Act("Cancel") {}, Act("Delete") { Media.bin(p.context, l, true) { if (!it) p.pages.toast.say("The items could not be deleted") } })
    }
    fun drop(p: dev.tenshell.kit.Page, l: List<Shot>) {
        if (l.isNotEmpty()) p.pages.dialog.ask("Delete ${what(l)} for Good?", "This can't be undone.", Act("Cancel") {}, Act("Delete") { Media.drop(p.context, l) { if (!it) p.pages.toast.say("The items could not be deleted") } })
    }

    /** Uses the middle of the picture as the wallpaper. */
    private fun paper(p: dev.tenshell.kit.Page, s: Shot) = Desk.work.execute {
        val b = try { ImageDecoder.decodeBitmap(ImageDecoder.createSource(p.context.contentResolver, s.uri)) { d, i, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; d.setTargetSampleSize(maxOf(1, minOf(i.size.width, i.size.height) / 1080)) } } catch (e: Exception) { null }
        paper(p, b?.let(Look::cover))
    }
    fun paper(p: dev.tenshell.kit.Page, b: Bitmap?) { if (b != null) Look.paper(p.context, b); p.post { p.pages.toast.say(if (b == null) "This picture can't be used" else "Wallpaper set") } }

    /** One picture's menu. [paper]: how the wallpaper is set. */
    fun of(p: dev.tenshell.kit.Page, s: Shot, paper: () -> Unit = { paper(p, s) }): List<Act> = listOfNotNull(
        Act("Share", "share-network", "S") { share(p, listOf(s)) },
        if (s.film) null else Act("Edit", "pencil-simple", "E") { edit(p, s) },
        if (!s.ours) null else Act(if (s.star) "Unfavorite" else "Favorite", if (s.star) "star-fill" else "star", "F") { star(p, listOf(s)) },
        if (s.film) null else Act("Set as Wallpaper", "image-square", "W", run = paper),
        if (!s.turns) null else Act("Rotate", "arrow-clockwise", "R") { turn(p, s) },
        if (!s.ours) null else Act("Move", "folder", "M") { p.pages.push(MovePage(p.context, listOf(s))) },
        Act("Properties", "info", "P") { p.pages.push(FactsPage(p.context, s)) },
        if (!s.ours) null else Act("Delete", "trash", "Del", last = true) { delete(p, listOf(s)) },
    )
    fun several(p: dev.tenshell.kit.Page, l: List<Shot>): List<Act> { val on = l.isNotEmpty(); val off = on && l.all { it.star }; return listOf(
        Act("Share", "share-network", "S", on) { share(p, l) }, Act("Favorite", if (off) "star-fill" else "star", "F", on) { star(p, l) },
        Act("Move", "folder", "M", on) { p.pages.push(MovePage(p.context, l)) }, Act("Delete", "trash", "Del", on, last = true) { delete(p, l) }) }
    fun binned(p: dev.tenshell.kit.Page, l: List<Shot>) = listOf(
        Act("Restore", "arrow-u-up-left", "R", l.isNotEmpty()) { Media.bin(p.context, l, false) { if (!it) p.pages.toast.say("Not restored") } },
        Act("Delete", "trash", "Del", l.isNotEmpty()) { drop(p, l) })
}

/** The app's first page. The side panel changes what it shows. [got]: choose pictures for another app instead of opening them. */
class PicturesPage(context: Context, private val films: Boolean? = null, private val many: Boolean = false, private val got: ((List<Uri>) -> Unit)? = null) : GridPage(context) {
    enum class On(val icon: String, val words: String, val none: String) {
        ALL("images", "Pictures", "No pictures or videos"), ALBUMS("folder", "Albums", "No albums"), STARS("star", "Favorites", "No favorites"), FILMS("film-strip", "Videos", "No videos"), BIN("trash", "Recently Deleted", "No deleted items")
    }
    private var on = On.ALL
    override val name get() = on.words
    override val none get() = on.none
    // BlackBerry 10 shows its pictures without a title bar.
    override val top get() = if (on == On.ALL && got == null) BAR else TOP
    override fun bar(c: Canvas) { if (top == TOP) super.bar(c) else { fill.color = colors.surface; c.drawRect(0f, 0f, W, BAR, fill) } }
    override val entry get() = on.name
    override fun entries() = On.entries.filter { got == null || it != On.BIN && it != On.FILMS }.map { Entry(it.name, it.icon, it.words) { turn(it) } }

    private val fit get() = Media.all.filter { films == null || it.film == films }
    override fun shots() = when (on) { On.ALL -> fit; On.STARS -> fit.filter { it.star }; On.FILMS -> fit.filter { it.film }; On.BIN -> Media.trash; On.ALBUMS -> emptyList() }
    override fun fresh() {
        show(if (on == On.ALBUMS) shelves(Media.albums(fit), { a -> if (got != null) emptyList() else AlbumPage.acts(this, a) }) { pages.push(AlbumPage(context, it.id, it.name, films, many, got)) } else if (on == On.BIN) lines(shots()) else months(shots()))
    }
    init { bars() }
    private fun bars() = foot.set {
        start = if (got != null) Foot.Start.BACK else Foot.Start.PANEL; onStart = { if (got != null) pages.back() else slide(if (panelOut) 0f else OPEN) }
        left = if (got != null) Act(if (on == On.ALL) "Albums" else "Pictures", if (on == On.ALL) "folder" else "images") { turn(if (on == On.ALL) On.ALBUMS else On.ALL) } else null
        main = if (got != null || on == On.BIN) null else Act("Camera", "camera") { Deeds.camera(this@PicturesPage) }
        dots = got == null; onDots = { pages.menu() }
    }
    private fun turn(to: On) { if (to == on) return; selectNone(); light(null); on = to; scroll.to(0f); bars(); fresh() }
    override fun back() = super.back() || if (on != On.ALL) { turn(On.ALL); true } else false

    override fun acts() = if (got != null) emptyList() else listOfNotNull(
        if (on == On.BIN) null else Act("Camera", "camera", "C") { Deeds.camera(this) },
        if (on == On.ALBUMS || on == On.BIN) null else Act("Slideshow", "slideshow", "L", shots().any { !it.film }) { pages.push(ViewPage.show(context, ::shots)) },
        if (on == On.ALBUMS) null else Act("Select More", "list-checks", on = shots().isNotEmpty()) { selectMore(null) },
        if (on == On.ALL && Look.ownPaper(context)) Act("Original Wallpaper", "image-square") { Desk.work.execute { Look.paper(context, null); post { pages.toast.say("Wallpaper set") } } } else null,
        if (on == On.BIN) Act("Delete All", "trash", on = Media.trash.isNotEmpty(), last = true) { Deeds.drop(this, Media.trash) } else null)
    override fun open(s: Shot) { if (got != null) got(listOf(s.uri)) else if (on == On.BIN) selectMore(s.key) else pages.push(ViewPage(context, s, ::shots)) }
    override fun held(s: Shot) = if (got != null) emptyList() else if (on == On.BIN) Deeds.binned(this, listOf(s)) + Act("Select More", "list-checks") { selectMore(s.key) } else super.held(s)
    override fun picked(keys: Set<String>) = if (got != null) AlbumPage.take(shots(), keys, got) else if (on == On.BIN) Deeds.binned(this, Media.trash.filter { it.key in keys }) else super.picked(keys)
    override fun came() { super.came(); if (many && got != null) selectMore(null) }
}

/** The pictures of one album. */
class AlbumPage(context: Context, private val id: Long, override val name: String, private val films: Boolean? = null, private val many: Boolean = false, private val got: ((List<Uri>) -> Unit)? = null) : GridPage(context) {
    override fun shots() = Media.all.filter { it.albumId == id && (films == null || it.film == films) }
    override fun fresh() { show(months(shots())); if (rows.isEmpty() && Media.ready) post { if (onTop) pages.pop() } }
    init {
        foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; if (got == null) { main = Act("Slideshow", "slideshow") { slides() }; dots = true; onDots = { pages.menu() } } }
    }
    private fun slides() { if (shots().any { !it.film }) pages.push(ViewPage.show(context, ::shots)) }
    override fun acts() = if (got != null) emptyList() else listOf(Act("Slideshow", "slideshow", "L", shots().any { !it.film }) { slides() }, Act("Camera", "camera", "C") { Deeds.camera(this) }, Act("Select More", "list-checks") { selectMore(null) })
    override fun open(s: Shot) { if (got != null) got(listOf(s.uri)) else pages.push(ViewPage(context, s, ::shots)) }
    override fun held(s: Shot) = if (got != null) emptyList() else super.held(s)
    override fun picked(keys: Set<String>) = if (got != null) take(shots(), keys, got) else super.picked(keys)
    override fun came() { super.came(); if (many && got != null) selectMore(null) }

    companion object {
        fun acts(p: GridPage, a: Album) = listOf(
            Act("Slideshow", "slideshow", "L", a.shots.any { !it.film }) { p.pages.push(ViewPage.show(p.context) { Media.all.filter { it.albumId == a.id } }) },
            Act("Share", "share-network", "S") { Deeds.share(p, a.shots) }, Act("Delete", "trash", "Del", last = true) { Deeds.delete(p, a.shots) })
        fun take(l: List<Shot>, keys: Set<String>, got: (List<Uri>) -> Unit) = listOf(Act("Add", "check", on = keys.isNotEmpty()) { got(l.filter { it.key in keys }.map { it.uri }) })
    }
}

/** Chooses the album to move pictures to. */
class MovePage(context: Context, private val what: List<Shot>) : GridPage(context) {
    override val name = if (what.size == 1) "Move To" else "Move ${what.size} Items To"
    override fun shots() = emptyList<Shot>()
    override fun open(s: Shot) {}
    override fun fresh() = show(shelves(Media.albums().filter { a -> what.any { it.albumId != a.id } }) { carry(it.folder) })
    init { foot.set { start = Foot.Start.BACK; onStart = { pages.back() }; main = Act("New Album", "folder-plus") { pages.push(NamePage(context, "New Album", "Enter album name", "") { n, _ -> pages.popTo(this@MovePage); carry("Pictures/$n/") }) } } }
    private fun carry(folder: String) {
        val under = pages.before(this); Media.move(context, what, folder) { ok -> (under ?: this).pages.toast.say(if (ok) "Moved" else "Some items could not be moved") }
        if (onTop) pages.pop() else if (under != null) pages.popTo(under)
    }
}
