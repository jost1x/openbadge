plugins {
    id("openbadge.kotlin.jvm")
}

// Pure Kotlin media pipeline: image model, transforms, and the baseline
// JPEG 4:4:4 encoder (ADR-0002). No Android, no native code.

dependencies {
    api(project(":core:protocol"))

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)
}
