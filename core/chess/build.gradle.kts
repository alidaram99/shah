plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}


dependencies {
    api(libs.chesslib)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}
