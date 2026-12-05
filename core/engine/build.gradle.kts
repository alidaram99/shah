import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)

}

// x86_64 is built only on request, for emulator/debug runs: -Pshah.engine.emulator=true
val emulatorAbi = providers.gradleProperty("shah.engine.emulator").map { it.toBoolean() }.getOrElse(false)

android {
    namespace = "io.miro.shah.core.engine"
    compileSdk = 36
    ndkVersion = "28.2.13676358"
    buildToolsVersion = "35.0.0"
    defaultConfig {
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
        ndk {
            // Release target is arm64-v8a only (ARCHITECTURE.md). No 32-bit ABI is built.
            abiFilters += listOf("arm64-v8a")
            if (emulatorAbi) abiFilters += listOf("x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON")
            }
        }
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isReturnDefaultValues = false
    }
}

/**
 * The analysis network is a pinned data file kept outside Git: the official Stockfish network
 * nn-ad9b42354671.nnue (its name is the first 12 hex digits of its SHA-256). The build refuses any other
 * bytes and ships it as the asset `nnue/nn-ad9b42354671.nnue`. Default location:
 * %SHAH_NNUE% or %LOCALAPPDATA%/Chesskey/toolchain/nnue/; override with -Pshah.nnue=<path>.
 * Mirrors chesskey Build 58's PrepareNetworkAsset task.
 */
abstract class PrepareNetworkAsset : DefaultTask() {
    @get:Input abstract val folder: Property<String>
    @get:InputFile abstract val network: RegularFileProperty
    @get:Input abstract val sha256: Property<String>
    @get:Input abstract val bytes: Property<Long>
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction fun copy() {
        val source = network.get().asFile
        check(source.length() == bytes.get()) { "Network $source has ${source.length()} bytes, expected ${bytes.get()}" }
        val digest = MessageDigest.getInstance("SHA-256")
        source.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = input.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        check(hex == sha256.get()) { "Network digest $hex does not match the pinned ${sha256.get()}" }
        val dir = outputDir.get().asFile.resolve(folder.get())
        dir.deleteRecursively(); dir.mkdirs()
        source.copyTo(dir.resolve(source.name), overwrite = true)
    }
}

// Keep in sync with io.miro.shah.core.engine.EngineProfile.
val nnueName = "nn-ad9b42354671.nnue"
val nnuePath = providers.gradleProperty("shah.nnue")
    .orElse(providers.environmentVariable("SHAH_NNUE"))
    .orElse(providers.environmentVariable("LOCALAPPDATA").map { "$it/Chesskey/toolchain/nnue/$nnueName" })
val prepareNnue = tasks.register<PrepareNetworkAsset>("prepareNnueAsset") {
    folder.set("nnue")
    network.set(layout.file(nnuePath.map { file(it) }))
    sha256.set("ad9b423546714137916bd38978af6fd68d7b8951bef25ff76bf43da72d6cb786")
    bytes.set(47_001_499L)
    outputDir.set(layout.buildDirectory.dir("generated/nnue-assets"))
}
androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(prepareNnue, PrepareNetworkAsset::outputDir)
    }
}

dependencies {
    api(project(":core:chess"))
    api(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    // On-device smoke test of the real Stockfish (emulator: build with -Pshah.engine.emulator=true).
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
