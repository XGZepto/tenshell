package dev.tester

/** As root: CLASSPATH=<apk> app_process / dev.tester.Mute 1. Nothing at all comes out of the phone until 0, or a restart. */
object Mute {
    @JvmStatic fun main(a: Array<String>) {
        val s = Class.forName("android.media.AudioSystem")
        s.getMethod("setMasterMute", java.lang.Boolean.TYPE).invoke(null, a.firstOrNull() != "0")
        println("muted " + s.getMethod("getMasterMute").invoke(null))
    }
}
