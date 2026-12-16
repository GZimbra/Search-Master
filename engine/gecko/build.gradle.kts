plugins {
    alias(libs.plugins.searchmaster.android.library)
    alias(libs.plugins.searchmaster.android.compose)
}

android {
    namespace = "io.github.gzimbra.searchmaster.engine.gecko"
}

dependencies {
    api(projects.engine.api)
    // Único módulo autorizado a depender do GeckoView (verificado em :architecture-tests).
    implementation(libs.geckoview)
    implementation(libs.kotlinx.coroutines.android)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
