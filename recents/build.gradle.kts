plugins { id("com.android.application") }

android {
    namespace = "dev.tenshell.recents"
    compileSdk = 37
    defaultConfig { applicationId = "dev.tenshell.recents"; minSdk = 37; targetSdk = 37; versionCode = 1; versionName = "0.1" }
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
}
