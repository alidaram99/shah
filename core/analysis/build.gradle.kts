plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}


dependencies {
    api(project(":core:chess"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
