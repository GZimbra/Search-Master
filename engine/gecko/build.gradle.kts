plugins {
    alias(libs.plugins.searchmaster.android.library)
    alias(libs.plugins.searchmaster.android.compose)
}

android {
    namespace = "io.github.gzimbra.searchmaster.engine.gecko"
    // O teste do visualizador de documentos carrega a mesma página que o app embute.
    sourceSets.getByName("androidTest").assets.srcDir("../../app/src/main/assets")
}

dependencies {
    api(projects.engine.api)
    // Único módulo autorizado a depender do GeckoView (verificado em :architecture-tests).
    implementation(libs.geckoview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.core.ktx)
}
