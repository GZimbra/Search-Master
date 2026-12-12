plugins {
    alias(libs.plugins.searchmaster.android.library)
    alias(libs.plugins.searchmaster.android.compose)
}

android {
    namespace = "io.github.gzimbra.searchmaster.engine.api"
}

dependencies {
    api(libs.kotlinx.coroutines.core)
}
