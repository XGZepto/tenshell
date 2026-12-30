package dev.tenshell.hub

import android.graphics.Bitmap
import android.net.Uri
import dev.tenshell.kit.Act

enum class State { NONE, SENDING, SENT, DELIVERED, FAILED }

/** One thing said. */
class Line(val id: Long, val mine: Boolean, val who: String, val text: String, val time: Long, val state: State = State.NONE, val picture: Uri? = null, val file: String? = null, val face: Bitmap? = null)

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
    fun send(text: String, picture: Uri? = null): String?
    fun again(line: Line) {}
    fun drop(line: Line)
    fun read()
    /** More to do with it: call, the app's own buttons. */
    fun acts(): List<Act>
    /** The title is pressed. */
    fun title()
    var draft: String
}
