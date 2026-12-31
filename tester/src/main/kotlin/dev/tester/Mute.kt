package dev.tester

/** Run as root: CLASSPATH=<apk> app_process / dev.tester.Mute 1. The phone is silent until 0 or a restart. */
object Mute {
    @JvmStatic fun main(a: Array<String>) {
        val s = Class.forName("android.media.AudioSystem")
        s.getMethod("setMasterMute", java.lang.Boolean.TYPE).invoke(null, a.firstOrNull() != "0")
        println("muted " + s.getMethod("getMasterMute").invoke(null))
    }
}
