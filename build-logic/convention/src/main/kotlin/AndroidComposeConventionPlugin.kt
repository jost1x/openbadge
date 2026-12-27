import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.getByType

/**
 * Enables Jetpack Compose on an Android module: applies the Compose compiler
 * plugin and wires the Compose BOM + UI baseline dependencies.
 */
class AndroidComposeConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.plugin.compose")

        val libs = extensions.getByType(VersionCatalogsExtension::class.java).named("libs")

        dependencies {
            // The BOM must be applied as a platform to contribute version
            // constraints (plain POM dependencies do not).
            add("implementation", platform(libs.findLibrary("androidx-compose-bom").get()))
            add("implementation", libs.findLibrary("androidx-compose-ui").get())
            add("implementation", libs.findLibrary("androidx-compose-ui-graphics").get())
            add("implementation", libs.findLibrary("androidx-compose-ui-tooling-preview").get())
            add("debugImplementation", libs.findLibrary("androidx-compose-ui-tooling").get())
            add(
                "androidTestImplementation",
                libs.findLibrary("androidx-compose-ui-test-junit4").get(),
            )
            add(
                "debugImplementation",
                libs.findLibrary("androidx-compose-ui-test-manifest").get(),
            )
        }
    }
}
