plugins { id("com.android.application") }

android {
    sourceSets { getByName("main") { res.setSrcDirs(listOf("../res", "src/main/res")) } }
    namespace = "dev.tenshell.recorder"
    compileSdk = 37
    defaultConfig { applicationId = "dev.tenshell.recorder"; minSdk = 37; targetSdk = 37; versionCode = 1; versionName = "0.1" }
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
    lint { checkReleaseBuilds = false }  // An overlay uses Android's private resource names.
}
