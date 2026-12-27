// Top-level build file. Plugin versions are declared in the version catalog
// and applied (or not) by individual modules; none are applied here.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    // Declares KGP 2.4.21 on the classpath, raising AGP 9's built-in Kotlin
    // (min 2.2.10) to the version Nordic BLE 2.0.0-beta13 metadata requires
    // while staying readable by Hilt 2.61's metadata reader (max 2.4.0).
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
}

// Nordic 2.0.0-beta13 pulls no.nordicsemi.kotlin:log-android 1.2.0, whose AAR
// metadata requires compileSdk 37; android-37 has no stable platform package
// yet. Force 1.1.0 (minCompileSdk 36) project-wide until the move to
// android-37. Nordic uses this library only for its internal log sinks.
// See docs/adr/0001.
subprojects {
    configurations.all {
        resolutionStrategy {
            force("no.nordicsemi.kotlin:log-android:1.1.0")
            force("no.nordicsemi.kotlin:log:1.1.0")
        }
    }
}
