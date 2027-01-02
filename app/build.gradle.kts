import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The build number goes up by one every time an APK is built (assemble*/install* tasks), before the build,
// so the APK carries the new one (as in VideoPlayer_Android).
// `-PkeepBuildNumber`: the same number again, for publish-release.ps1, which builds the release of an already committed version.
// `-Pprobe`: a second app of its own beside the user's one, com.diemonic.myBrowser.probe, for checks that need a clean one (tools/phone.sh, `PKG`).
val isProbe = providers.gradleProperty("probe").isPresent
val buildNumberFile = rootProject.file("build-number.json")
val buildNumber: Int = run {
    val current = Regex("\"build\"\\s*:\\s*(\\d+)").find(buildNumberFile.takeIf { it.exists() }?.readText().orEmpty())
        ?.groupValues?.get(1)?.toInt() ?: 0
    val building = gradle.startParameter.taskNames.any { t ->
        val name = t.substringAfterLast(':')
        // The demo version is only for tools/screenshots and is never given to anyone.
        (name.startsWith("assemble") || name.startsWith("install")) && !name.endsWith("Demo")
    }
    if (!building || isProbe || providers.gradleProperty("keepBuildNumber").isPresent) return@run current
    (current + 1).also {
        buildNumberFile.writeText("{ \"build\": $it }\n")
        println("[build] build number $it")
    }
}

// Signing key of this computer: keystore.properties (not in git, see keystore.properties.example). Without it — the standard debug key.
val keystore = rootProject.file("keystore.properties").takeIf { it.exists() }
    ?.let { f -> Properties().apply { f.inputStream().use(::load) } }

android {
    // The package of the code only; the app's own name in Android is applicationId.
    namespace = "com.lokal.browser"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    signingConfigs {
        if (keystore != null) getByName("debug") {
            storeFile = file(keystore.getProperty("storeFile"))
            storePassword = keystore.getProperty("storePassword")
            keyAlias = keystore.getProperty("keyAlias")
            keyPassword = keystore.getProperty("keyPassword")
        }
    }

    defaultConfig {
        applicationId = "com.diemonic.myBrowser"
        minSdk = 26
        targetSdk = 36
        versionCode = buildNumber.coerceAtLeast(1)
        // The build number is the version's last part: 1.0.40 is build 40.
        versionName = "1.0.$buildNumber"
    }

    buildTypes {
        // The release has the same key as the debug one: each installs over the other and the data stays.
        if (keystore != null) release { signingConfig = signingConfigs.getByName("debug") }
        if (isProbe) configureEach { applicationIdSuffix = ".probe" }
        // For tools/screenshots: a separate app with invented data (src/demo), installed only while the pictures are taken.
        create("demo") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".demo"
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

// The APK carries the version (with the build): app/build/outputs/apk/<build type>/MyBrowser_v1.0.40.apk
androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            (output as? com.android.build.api.variant.impl.VariantOutputImpl)?.outputFileName
                ?.set("MyBrowser_${if (isProbe) "probe" else "v${android.defaultConfig.versionName}"}.apk")
        }
    }
}

// `check-services.ps1` — are the outside services alive (LiveServicesTest): real requests, so not a part of the ordinary tests.
// The result goes to a file: the script shows it, Gradle's own output spoils Russian letters.
val isServiceCheck = gradle.startParameter.taskNames.any { it.substringAfterLast(':') == "checkServices" }
tasks.withType<Test>().configureEach {
    // The tests read the language files themselves: a changed one must not leave the old result standing.
    inputs.dir("src/main/assets/locales").withPathSensitivity(PathSensitivity.RELATIVE)
    if (isServiceCheck) {
        filter.includeTestsMatching("*.LiveServicesTest")
        outputs.upToDateWhen { false }
        systemProperty("services.report", layout.buildDirectory.file("reports/services.txt").get().asFile.path)
    } else exclude("**/LiveServicesTest*")
}
tasks.register("checkServices") { dependsOn("testDebugUnitTest") }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.webkit:webkit:1.18.0")
    testImplementation("junit:junit:4.13.2")
    // Android's org.json is a stub in JVM unit tests.
    testImplementation("org.json:json:20240303")
}
