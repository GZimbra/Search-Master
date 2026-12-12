plugins {
    alias(libs.plugins.searchmaster.android.library)
}

android {
    namespace = "io.github.gzimbra.searchmaster.core.common"
}

dependencies {
    api(libs.kotlinx.coroutines.android)
}
