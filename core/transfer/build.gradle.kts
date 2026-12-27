plugins {
    id("openbadge.kotlin.jvm")
}

// Transfer engine: pure Kotlin JVM so the whole state machine is unit-testable
// against the protocol module's fake transport.

dependencies {
    api(project(":core:protocol"))
    implementation(libs.kotlinx.coroutines.core)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(testFixtures(project(":core:protocol")))
}
