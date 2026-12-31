package dev.tenshell.kit

import java.util.concurrent.Executors

/** Background threads for reading and writing. Window moves must not wait here, so swipes stay responsive. */
object Desk { val work = Executors.newFixedThreadPool(3) }
