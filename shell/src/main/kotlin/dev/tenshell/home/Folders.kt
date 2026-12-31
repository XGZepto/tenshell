package dev.tenshell.home

/** Home screen folders, saved one per line: key, name and apps, separated by tabs. */
object Folders {
    const val PREFIX = "folder-"
    class Kept(val key: String, val name: String, val apps: List<String>)

    fun parse(text: String) = text.lines().map { it.split('\t') }.filter { it.size > 2 && it[0].startsWith(PREFIX) }.map { Kept(it[0], it[1], it.drop(2)) }
    fun text(all: List<Kept>) = all.joinToString("\n") { (listOf(it.key, clean(it.name)) + it.apps).joinToString("\t") }
    fun clean(name: String) = name.replace(Regex("\\s+"), " ").trim()

    /** The first folder number that is not in use. */
    fun number(keys: List<String>): Int { var n = 1; while (PREFIX + n in keys) n++; return n }

    /** Updates [list] after folder [at] changes: the folder stays, or becomes its last app, or is removed. */
    fun <T> left(list: List<T>, at: Int, inside: List<T>, folder: (List<T>) -> T): List<T> =
        list.take(at) + (if (inside.size > 1) listOf(folder(inside)) else inside) + list.drop(at + 1)
}
