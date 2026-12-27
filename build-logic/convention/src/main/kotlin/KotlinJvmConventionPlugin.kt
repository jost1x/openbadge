import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.jvm.toolchain.JavaLanguageVersion

/**
 * Pure Kotlin/JVM module (no Android). Used for protocol logic that must stay
 * independent of the Android framework so it is trivially unit-testable.
 */
class KotlinJvmConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")

        val libs = extensions.getByType(VersionCatalogsExtension::class.java).named("libs")
        // Bytecode source/target stays at javaVersion for interop; the toolchain
        // is the JDK actually used to compile.
        val toolchainVersion = libs.findVersion("javaToolchain").get().requiredVersion

        extensions.configure(JavaPluginExtension::class.java) {
            toolchain {
                languageVersion.set(JavaLanguageVersion.of(toolchainVersion))
            }
        }

        tasks.withType(org.gradle.api.tasks.testing.Test::class.java).configureEach {
            useJUnitPlatform()
        }
    }
}
