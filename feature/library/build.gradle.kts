plugins {
    alias(libs.plugins.searchmaster.android.library)
    alias(libs.plugins.searchmaster.android.compose)
}

android {
    namespace = "io.github.gzimbra.searchmaster.feature.library"
}

dependencies {
    implementation(projects.core.data)
    implementation(projects.core.designsystem)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
}
