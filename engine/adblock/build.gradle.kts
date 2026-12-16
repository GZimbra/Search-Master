plugins {
    alias(libs.plugins.searchmaster.android.library)
}

android {
    namespace = "io.github.gzimbra.searchmaster.engine.adblock"
}

dependencies {
    api(projects.engine.api)
}
