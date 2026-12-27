plugins {
    id("openbadge.android.library")
    id("openbadge.android.hilt")
}

android {
    namespace = "com.openbadge.core.common"
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
