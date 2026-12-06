plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "io.miro.shah.core.data"
    compileSdk = 36
    buildToolsVersion = "35.0.0"
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        // Room runs on the JVM in unit tests through a JDBC-backed SQLiteDriver (see src/test/.../JdbcSQLiteDriver.kt);
        // the few Android stubs Room touches (Context, Looper) must return defaults instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

ksp {
    // Exported Room schemas (one JSON per version) are committed: they are the base for every future migration.
    arg("room.schemaLocation", "$projectDir/schemas")
    arg("room.generateKotlin", "true")
}

dependencies {
    api(project(":core:analysis"))
    api(project(":core:sources"))
    api(project(":core:engine"))
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    // Align WorkManager's transitive androidx.core/lifecycle with the app's versions (the only ones in the offline cache).
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    // Already in the offline cache (Room's compiler uses it); gives Room a real SQLite on the JVM.
    testImplementation(libs.sqlite.jdbc)
}
