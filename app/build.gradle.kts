plugins {
    id("openbadge.android.application")
    id("openbadge.android.compose")
    id("openbadge.android.hilt")
}

android {
    namespace = "com.openbadge"

    defaultConfig {
        applicationId = "com.openbadge"
        versionCode = 2
        // v0.2.0 work in progress; drop -SNAPSHOT when the GIF path is validated
        // on hardware and tagged.
        versionName = "0.2.0-SNAPSHOT"
        resourceConfigurations += listOf("en", "es")
    }

    buildTypes {
        release {
            // R8 with the AGP default + proguard files below.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    buildFeatures {
        // Expose versionName to the foundation screen.
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:protocol"))
    implementation(project(":core:transfer"))
    implementation(project(":core:media"))
    implementation(project(":core:bluetooth"))
    implementation(project(":core:designsystem"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.hilt.android)
    implementation(libs.androidx.hilt.navigation.compose)

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.turbine)
}
