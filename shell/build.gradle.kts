import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins { id("com.android.application") }

android {
    namespace = "dev.tenshell"
    compileSdk = 37
    defaultConfig { applicationId = "dev.tenshell"; minSdk = 37; targetSdk = 37; versionCode = 1; versionName = "0.1" }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
    // The word lists are stored uncompressed so they can be memory-mapped.
    androidResources { noCompress += "words" }
    packaging { resources { pickFirsts += listOf("META-INF/LICENSE.md", "META-INF/NOTICE.md", "META-INF/mailcap", "META-INF/mimetypes.default") } }
}

// Android's framework jar with hidden APIs (tools/stubs.sh). Used for compiling only, never packaged.
val framework = rootProject.file("stubs/framework.jar")

dependencies {
    // QR codes and barcodes in the camera (Apache 2.0).
    implementation("com.google.zxing:core:3.5.3")
    compileOnly(files(framework))
    // IMAP, SMTP and MIME support (EPL 2.0).
    implementation("com.sun.mail:android-mail:1.6.8")
    implementation("com.sun.mail:android-activation:1.6.8")
    testImplementation(kotlin("test-junit"))
}

// It must come before android.jar, or the hidden APIs do not resolve.
afterEvaluate {
    tasks.withType<KotlinCompile>().matching { !it.name.contains("Test") }.configureEach {
        val agp = libraries.from.toList()
        libraries.setFrom(framework, agp)
    }
}
