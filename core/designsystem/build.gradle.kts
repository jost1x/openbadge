plugins {
    id("openbadge.android.library")
    id("openbadge.android.compose")
}

android {
    namespace = "com.openbadge.core.designsystem"
}

dependencies {
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
}
