package dev.tenshell.kit

/** An action in a bar, menu or dialog. [held]: its long press menu in a row. [last]: set apart at the bottom. */
class Act(val name: String, val icon: String = "", val letter: String? = null, val on: Boolean = true, val last: Boolean = false, val held: (() -> Held?)? = null, val run: () -> Unit)
