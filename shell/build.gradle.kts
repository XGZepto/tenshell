import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins { id("com.android.application") }

android {
    namespace = "dev.tenshell"
    compileSdk = 37
    defaultConfig { applicationId = "dev.tenshell"; minSdk = 37; targetSdk = 37; versionCode = 1; versionName = "0.1" }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
}

// The phone's own framework, hidden members included (tools/stubs.sh); compiled against, never packaged.
val framework = rootProject.file("stubs/framework.jar")

dependencies {
    compileOnly(files(framework))
    testImplementation(kotlin("test-junit"))
}

// It must come before android.jar, or the hidden members do not resolve.
afterEvaluate {
    tasks.withType<KotlinCompile>().matching { !it.name.contains("Test") }.configureEach {
        val agp = libraries.from.toList()
        libraries.setFrom(framework, agp)
    }
}
