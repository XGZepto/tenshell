package dev.tenshell.kit

/** Something to do: in a bar, a menu, a dialog. [last] stands apart at a menu's foot, as Delete does. */
class Act(val name: String, val icon: String = "", val letter: String? = null, val on: Boolean = true, val last: Boolean = false, val run: () -> Unit)
