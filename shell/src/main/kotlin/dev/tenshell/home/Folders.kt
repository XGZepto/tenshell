package dev.tenshell.home

/** Folders on home, as they are kept: one to a line, its key, its name and its apps between tabs. */
object Folders {
    const val PREFIX = "folder-"
    class Kept(val key: String, val name: String, val apps: List<String>)

    fun parse(text: String) = text.lines().map { it.split('\t') }.filter { it.size > 2 && it[0].startsWith(PREFIX) }.map { Kept(it[0], it[1], it.drop(2)) }
    fun text(all: List<Kept>) = all.joinToString("\n") { (listOf(it.key, clean(it.name)) + it.apps).joinToString("\t") }
    fun clean(name: String) = name.replace(Regex("\\s+"), " ").trim()

    /** The first number no folder has. */
    fun number(keys: List<String>): Int { var n = 1; while (PREFIX + n in keys) n++; return n }

    /** [list] without the one at [at], what is left of it there instead: the folder, its last app, or nothing. */
    fun <T> left(list: List<T>, at: Int, inside: List<T>, folder: (List<T>) -> T): List<T> =
        list.take(at) + (if (inside.size > 1) listOf(folder(inside)) else inside) + list.drop(at + 1)
}
