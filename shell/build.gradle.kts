import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins { id("com.android.application") }

android {
    namespace = "dev.tenshell"
    compileSdk = 37
    defaultConfig { applicationId = "dev.tenshell"; minSdk = 37; targetSdk = 37; versionCode = 1; versionName = "0.1" }
    buildTypes { release { isMinifyEnabled = false; signingConfig = signingConfigs.getByName("debug") } }
    // The keyboard's word lists are read where they lie.
    androidResources { noCompress += "words" }
    packaging { resources { pickFirsts += listOf("META-INF/LICENSE.md", "META-INF/NOTICE.md", "META-INF/mailcap", "META-INF/mimetypes.default") } }
}

// The phone's own framework, hidden members included (tools/stubs.sh); compiled against, never packaged.
val framework = rootProject.file("stubs/framework.jar")

dependencies {
    compileOnly(files(framework))
    // Mail as it goes over the wire: IMAP, SMTP and MIME (EPL 2.0).
    implementation("com.sun.mail:android-mail:1.6.8")
    implementation("com.sun.mail:android-activation:1.6.8")
    testImplementation(kotlin("test-junit"))
}

// It must come before android.jar, or the hidden members do not resolve.
afterEvaluate {
    tasks.withType<KotlinCompile>().matching { !it.name.contains("Test") }.configureEach {
        val agp = libraries.from.toList()
        libraries.setFrom(framework, agp)
    }
}
