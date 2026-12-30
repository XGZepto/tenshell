package dev.tenshell.hub

import android.graphics.Bitmap
import android.net.Uri
import dev.tenshell.kit.Act

enum class State { NONE, SENDING, SENT, DELIVERED, FAILED }

/** What came with a message, or goes with one. */
class Bit(val at: Uri, val type: String, val name: String) {
    val picture get() = type.startsWith("image/"); val film get() = type.startsWith("video/")
    val shown get() = picture || film
    val icon get() = when { type.startsWith("audio/") -> "music-note"; type.contains("vcard") || type.contains("vCard") -> "identification-card"; type.contains("calendar") -> "calendar-blank"; type.contains("pdf") -> "file-pdf"; type.startsWith("text/") -> "file-text"; type.startsWith("image/") -> "image"; type.startsWith("video/") -> "film-strip"; else -> "file" }
}

/** One thing said. [waits]: it lies at the network still. */
class Line(val id: Long, val mine: Boolean, val who: String, val text: String, val time: Long, val state: State = State.NONE, val bits: List<Bit> = emptyList(), val face: Bitmap? = null, val fresh: Boolean = false, val waits: Boolean = false)

/** Not sent yet: words, what goes with them, and to whom. */
class Draft(val text: String, val files: List<Uri> = emptyList(), val to: List<String> = emptyList(), val time: Long = System.currentTimeMillis()) {
    val none get() = text.isBlank() && files.isEmpty()
    val brief get() = "Draft: " + text.ifBlank { "Picture" }.replace('\n', ' ')
    fun kept() = listOf(text, files.joinToString("\n"), to.joinToString("\n"), "$time").joinToString("\u0001")
    companion object {
        fun of(s: String): Draft {
            val p = s.split('\u0001')
            fun l(n: Int): List<String> = p.getOrNull(n).orEmpty().split('\n').filter { it.isNotEmpty() }
            return Draft(p[0], l(1).map(Uri::parse), l(2), p.getOrNull(3)?.toLongOrNull() ?: 0L)
        }
    }
}

/** A conversation, wherever it is kept: texts of the phone, or what an app's notifications told. */
interface Talk {
    val key: String
    val name: String
    /** Under the name: a number, the app. */
    val sub: String
    val face: Bitmap?
    val group: Boolean
    val app: String?
    /** Not for the main thread. */
    fun lines(): List<Line>
    val canSend: Boolean
    val canAttach: Boolean get() = false
    /** What to answer, as the app or the phone proposes. */
    val hints: List<String>
    /** Null when it is on its way, or why not. */
    fun send(text: String, files: List<Uri> = emptyList()): String?
    fun again(line: Line) {}
    fun drop(line: Line)
    fun read()
    /** More to do with it: call, the app's own buttons. */
    fun acts(): List<Act>
    /** The title is pressed. */
    fun title()
    var draft: Draft?
    /** Who is in it, where that is known. */
    val people: List<String> get() = emptyList()
    /** Brings what lies at the network. */
    fun fetch(line: Line) {}
}
