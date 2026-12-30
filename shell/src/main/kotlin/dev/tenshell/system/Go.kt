package dev.tenshell.system

import android.app.ActivityOptions
import android.os.Bundle
import android.window.SplashScreen

/** How we start apps: no badge of the app in the middle of its page as it comes in. */
object Go {
    fun plain(): Bundle = ActivityOptions.makeBasic().setSplashScreenStyle(SplashScreen.SPLASH_SCREEN_STYLE_SOLID_COLOR)
        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS).toBundle()
}
