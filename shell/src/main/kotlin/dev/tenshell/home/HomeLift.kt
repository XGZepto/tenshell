package dev.tenshell.home

import dev.tenshell.system.HubSlide
import dev.tenshell.system.Lift
import dev.tenshell.system.ShellService
import dev.tenshell.system.Swipe

/** The swipe up on home: its pages grow small under the finger, and on the Hub home shows its edge. */
class HomeLift(private val home: HomeView, private val done: () -> Unit) : Lift {
    private val hub = home.atHub
    private var lift = 0f
    private val slide: HubSlide = HubSlide { home.held(lift, slidePx()) }
    private fun slidePx(): Float = slide.px
    override var running = true; private set
    override var anchorX = 0f
    override var anchorY = 0f
    override var taken = false
        set(on) { field = on; if (on) { home.liftStart(); ShellService.bar?.percent = true } }

    override fun move(x: Float, y: Float) {
        lift = Swipe.lift(anchorY, y)
        if (!hub) slide.move(x - anchorX, x)
        home.held(lift, slide.px)
    }

    override fun release(x: Float, y: Float, up: Float, canceled: Boolean) {
        if (!taken) { running = false; done(); return }
        ShellService.bar?.percent = false
        val goes = !canceled && !slide.undone && Swipe.release(lift, up) == Swipe.End.HOME
        val slid = slide.px > 0f
        val end = { running = false; done() }
        if (slide.committed && !canceled) slide.toHub { home.liftToHub(); end() }
        else { if (slid) slide.back(139f); home.liftEnd(goes, slid, x - anchorX, end) }
    }
}
