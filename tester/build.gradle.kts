plugins { id("com.android.application") }

android {
    namespace = "dev.tester"
    compileSdk = 37
    defaultConfig { applicationId = "dev.tester"; minSdk = 34; targetSdk = 37; versionCode = 1; versionName = "1" }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
}
