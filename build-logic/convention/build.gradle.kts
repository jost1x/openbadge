import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    // External Kotlin (not `kotlin-dsl` embedded): convention code must read
    // Gradle plugins compiled with recent Kotlin metadata (AGP 8.11,
    // KGP 2.4, KSP 2.3), which Gradle 8.14's embedded compiler cannot.
    `java-gradle-plugin`
    alias(libs.plugins.kotlin.jvm)
    // Treat Gradle's Action<T> lambda parameters as receivers, the same way
    // Gradle's own Kotlin DSL scripts do.
    alias(libs.plugins.kotlin.sam.with.receiver)
}

samWithReceiver {
    annotation("org.gradle.api.HasImplicitReceiver")
}

group = "com.openbadge.buildlogic"

dependencies {
    // Kotlin DSL accessors (org.gradle.kotlin.dsl.* helpers) when not using
    // the embedded `kotlin-dsl` plugin.
    implementation(gradleKotlinDsl())

    // Make the Android, Kotlin, and other Gradle plugins available to
    // convention plugin implementations.
    compileOnly(libs.android.gradlePlugin)
    compileOnly(libs.kotlin.gradlePlugin)
    compileOnly(libs.compose.gradlePlugin)
    compileOnly(libs.ksp.gradlePlugin)
    compileOnly(libs.hilt.gradlePlugin)
}

tasks.withType<KotlinJvmCompile>().configureEach {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.withType<JavaCompile>().configureEach {
    sourceCompatibility = "17"
    targetCompatibility = "17"
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = "openbadge.android.application"
            implementationClass = "AndroidApplicationConventionPlugin"
        }
        register("androidLibrary") {
            id = "openbadge.android.library"
            implementationClass = "AndroidLibraryConventionPlugin"
        }
        register("androidCompose") {
            id = "openbadge.android.compose"
            implementationClass = "AndroidComposeConventionPlugin"
        }
        register("androidHilt") {
            id = "openbadge.android.hilt"
            implementationClass = "AndroidHiltConventionPlugin"
        }
        register("kotlinJvm") {
            id = "openbadge.kotlin.jvm"
            implementationClass = "KotlinJvmConventionPlugin"
        }
    }
}
