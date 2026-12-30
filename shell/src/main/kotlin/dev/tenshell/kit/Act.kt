package dev.tenshell.kit

/** Something to do: in a bar, a menu, a dialog. [held]: its own menu where it is a cell. [last] stands apart at a menu's foot, as Delete does. */
class Act(val name: String, val icon: String = "", val letter: String? = null, val on: Boolean = true, val last: Boolean = false, val held: (() -> Held?)? = null, val run: () -> Unit)
