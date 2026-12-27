plugins {
    id("openbadge.android.library")
}

android {
    namespace = "com.openbadge.core.bluetooth"
}

dependencies {
    api(project(":core:common"))
    api(project(":core:protocol"))

    api(libs.kotlinx.coroutines.core)

    // Nordic Kotlin BLE Library 2.0 is the required transport implementation.
    // The concrete Nordic-backed BadgeTransport is bound in a follow-up task
    // where it can be compiled against the resolved beta API surface. For now
    // the module exposes the transport boundary + an in-memory fake, so the
    // transfer engine can be built and unit-tested without hardware.
    compileOnly(libs.nordic.ble.client.android)
    testImplementation(libs.nordic.ble.client.android)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
