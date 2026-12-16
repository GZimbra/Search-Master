plugins {
    alias(libs.plugins.searchmaster.android.library)
    alias(libs.plugins.searchmaster.android.compose)
}

android {
    namespace = "io.github.gzimbra.searchmaster.feature.browser"
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.engine.api)
    implementation(projects.feature.tabs)
    implementation(projects.core.designsystem)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.gson)
}
