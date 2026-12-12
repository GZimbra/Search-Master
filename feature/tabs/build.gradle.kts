plugins {
    alias(libs.plugins.searchmaster.android.library)
    alias(libs.plugins.searchmaster.android.compose)
}

android {
    namespace = "io.github.gzimbra.searchmaster.feature.tabs"
}

dependencies {
    api(projects.engine.api)
    testImplementation(libs.kotlinx.coroutines.test)
}
