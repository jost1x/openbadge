import com.android.build.api.dsl.LibraryExtension
import com.openbadge.buildlogic.configureAndroidCommon
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.configure

/**
 * Applies Android library configuration shared by every core/feature module.
 */
class AndroidLibraryConventionPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        // AGP 9 built-in Kotlin (see AndroidApplicationConventionPlugin).
        pluginManager.apply("com.android.library")

        extensions.configure(LibraryExtension::class.java) {
            configureAndroidCommon(this)
        }
    }
}
