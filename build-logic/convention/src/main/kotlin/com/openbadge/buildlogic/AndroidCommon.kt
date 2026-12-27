package com.openbadge.buildlogic

import com.android.build.api.dsl.CommonExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension

/**
 * Shared configuration for every Android module (app or library).
 * Keeps SDK levels, Java/Kotlin targets, and Lint options in one place.
 *
 * Written against the AGP 9 DSL, where `CommonExtension` has no type
 * parameters and nested blocks take Kotlin function types; property access
 * through the getters/setters is used directly from convention code.
 */
internal fun Project.configureAndroidCommon(
    commonExtension: CommonExtension,
) {
    val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")

    commonExtension.compileSdk = libs.sdkVersion("compileSdk").toInt()
    libs.findVersion("compileSdkMinor").ifPresent { minor ->
        commonExtension.compileSdkMinor = minor.requiredVersion.toInt()
    }
    commonExtension.defaultConfig.minSdk = libs.sdkVersion("minSdk").toInt()
    commonExtension.compileOptions.sourceCompatibility = libs.javaVersion("javaVersion")
    commonExtension.compileOptions.targetCompatibility = libs.javaVersion("javaVersion")
    commonExtension.lint.abortOnError = true
    commonExtension.lint.warningsAsErrors = false

    // JVM unit tests run on JUnit 5 (Jupiter).
    tasks.withType(Test::class.java).configureEach {
        useJUnitPlatform()
    }

    // AGP 9 built-in Kotlin still exposes the top-level `kotlin {}` extension;
    // set jvmTarget to match the Java compileOptions above (same pattern the
    // working MAF project uses via `kotlin { compilerOptions { jvmTarget } }`).
    extensions.configure<KotlinAndroidProjectExtension> {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }
}

internal fun VersionCatalog.sdkVersion(key: String): String =
    findVersion(key).get().requiredVersion

internal fun VersionCatalog.javaVersion(key: String): JavaVersion =
    JavaVersion.toVersion(findVersion(key).get().requiredVersion)
