plugins {
    id("openbadge.kotlin.jvm")
    `java-test-fixtures`
}

// Pure Kotlin: no Android, no Nordic BLE. Protocol framing/serialization must
// stay framework-independent so it is unit-testable and reusable.

dependencies {
    // api: the transport interfaces expose Flow types in their public API.
    api(libs.kotlinx.coroutines.core)

    testFixturesApi(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}
