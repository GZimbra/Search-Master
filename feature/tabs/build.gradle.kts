plugins {
    alias(libs.plugins.searchmaster.android.library)
    alias(libs.plugins.searchmaster.android.compose)
}

android {
    namespace = "io.github.gzimbra.searchmaster.feature.tabs"
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.designsystem)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    api(projects.engine.api)
    testImplementation(libs.kotlinx.coroutines.test)
}
