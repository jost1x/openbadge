plugins {
    id("openbadge.android.library")
    id("openbadge.android.hilt")
}

android {
    namespace = "com.openbadge.core.bluetooth"
}

dependencies {
    api(project(":core:common"))
    api(project(":core:protocol"))

    api(libs.kotlinx.coroutines.core)
    implementation(libs.nordic.ble.client.android)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
