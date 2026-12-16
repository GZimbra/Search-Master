plugins {
    alias(libs.plugins.searchmaster.android.library)
    alias(libs.plugins.searchmaster.android.compose)
}

android {
    namespace = "io.github.gzimbra.searchmaster.core.designsystem"
}

dependencies {
    api(projects.core.common)
}
