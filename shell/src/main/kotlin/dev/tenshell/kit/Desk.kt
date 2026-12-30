package dev.tenshell.kit

import java.util.concurrent.Executors

/** Reading and writing away from the picture. Not where windows are moved: a long list must not hold a swipe up. */
object Desk { val work = Executors.newFixedThreadPool(3) }
