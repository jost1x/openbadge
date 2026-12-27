import com.android.build.api.dsl.ApplicationExtension
import com.openbadge.buildlogic.configureAndroidCommon
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.getByType

/**
 * Applies Android application configuration to the :app module.
 */
class AndroidApplicationConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        // AGP 9 built-in Kotlin: org.jetbrains.kotlin.android must NOT be
        // applied; com.android.application compiles Kotlin sources itself.
        pluginManager.apply("com.android.application")

        val libs = extensions.getByType(VersionCatalogsExtension::class.java).named("libs")

        extensions.configure(ApplicationExtension::class.java) {
            configureAndroidCommon(this)
            defaultConfig.targetSdk =
                libs.findVersion("targetSdk").get().requiredVersion.toInt()
        }
    }
}
