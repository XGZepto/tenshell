package dev.tenshell.system

import android.app.ActivityOptions
import android.os.Bundle
import android.window.SplashScreen

/** Options for starting apps, with a plain splash screen and no app icon. */
object Go {
    fun plain(): Bundle = ActivityOptions.makeBasic().setSplashScreenStyle(SplashScreen.SPLASH_SCREEN_STYLE_SOLID_COLOR)
        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS).toBundle()
}
