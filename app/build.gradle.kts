import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val emulatorAbi = providers.gradleProperty("shah.engine.emulator").map { it.toBoolean() }.getOrElse(false)

val sourceRevision: String = providers.exec {
    commandLine("git", "rev-parse", "--short=12", "HEAD")
    isIgnoreExitValue = true
}.standardOutput.asText.map { it.trim().ifEmpty { "unversioned" } }.getOrElse("unversioned")

// ---- Version: single source of truth is <repo>/version.properties (also read by tools/release/publish.ps1).
val versionProps = Properties().apply {
    rootProject.file("version.properties").inputStream().use { load(it) }
}
val shahVersionName: String = versionProps.getProperty("versionName")
    ?: error("version.properties: versionName missing")
val shahVersionCode: Int = versionProps.getProperty("versionCode")?.toIntOrNull()
    ?: error("version.properties: versionCode missing or not a number")
require(Regex("""\d+\.\d+\.\d+""").matches(shahVersionName)) { "versionName must be MAJOR.MINOR.PATCH" }

// ---- Release signing (docs/RELEASE.md). Secrets live ONLY in a gitignored signing.properties:
//   -Pshah.signing=<path>  >  env SHAH_SIGNING  >  <repo>/private/signing/signing.properties
//   >  <main checkout>/private/signing/signing.properties (when building from a git worktree).
// Keys: storeFile (relative to the properties file, or absolute), storePassword, keyAlias, keyPassword.
val signingPropsFile: File? = run {
    if (providers.gradleProperty("shah.skipSigning").orNull == "true") return@run null
    val explicit = (findProperty("shah.signing") as String?) ?: System.getenv("SHAH_SIGNING")
    if (explicit != null) return@run file(explicit).also {
        require(it.isFile) { "shah.signing points to a missing file: $it" }
    }
    val local = rootProject.file("private/signing/signing.properties")
    if (local.isFile) return@run local
    val commonDir = providers.exec {
        commandLine("git", "rev-parse", "--path-format=absolute", "--git-common-dir")
        isIgnoreExitValue = true
    }.standardOutput.asText.map { it.trim() }.getOrElse("")
    commonDir.takeIf { it.isNotEmpty() }?.let { File(it).parentFile?.resolve("private/signing/signing.properties") }
        ?.takeIf { it.isFile }
}
val signingProps: Properties? = signingPropsFile?.let { f ->
    Properties().apply { f.inputStream().use { load(it) } }
}

android {
    namespace = "io.miro.shah"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "io.miro.shah"
        minSdk = 26
        targetSdk = 36
        versionCode = shahVersionCode
        versionName = shahVersionName
        buildConfigField("String", "SOURCE_REVISION", "\"$sourceRevision\"")
        // Updater (:core:update). Release applicationId the manifest must name; debug builds disable the updater.
        buildConfigField("String", "RELEASE_APPLICATION_ID", "\"io.miro.shah\"")
        val manifestUrl = (findProperty("shah.updateManifestUrl") as String?)
            ?: "https://github.com/alidaram99/shah/releases/latest/download/update.json"
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$manifestUrl\"")
        ndk {
            abiFilters += listOf("arm64-v8a")
            // Emulator runs only (same switch as :core:engine): -Pshah.engine.emulator=true adds x86_64.
            if (emulatorAbi) abiFilters += "x86_64"
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (signingProps != null) {
            create("release") {
                val dir = signingPropsFile!!.parentFile
                val store = signingProps.getProperty("storeFile") ?: error("signing.properties: storeFile missing")
                storeFile = File(store).let { if (it.isAbsolute) it else File(dir, store) }
                storePassword = signingProps.getProperty("storePassword") ?: error("signing.properties: storePassword missing")
                keyAlias = signingProps.getProperty("keyAlias") ?: error("signing.properties: keyAlias missing")
                keyPassword = signingProps.getProperty("keyPassword") ?: error("signing.properties: keyPassword missing")
                enableV1Signing = false // minSdk 26: v2 + v3 are enough
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions { unitTests.isReturnDefaultValues = true }
}


if (signingProps == null) {
    logger.warn(
        "Shah: no signing.properties found (-Pshah.signing / SHAH_SIGNING / private/signing/). " +
            "Release APKs will be UNSIGNED and cannot be installed or published. See docs/RELEASE.md."
    )
}

dependencies {
    implementation(project(":core:chess"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:engine"))
    implementation(project(":core:analysis"))
    implementation(project(":core:sources"))
    implementation(project(":core:data"))
    implementation(project(":core:coach"))
    implementation(project(":core:update"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.androidx.work.runtime.ktx)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
