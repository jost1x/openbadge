plugins {
    id("openbadge.kotlin.jvm")
}

// Pure Kotlin: no Android, no Nordic BLE. Protocol framing/serialization must
// stay framework-independent so it is unit-testable and reusable.

dependencies {
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)
}
