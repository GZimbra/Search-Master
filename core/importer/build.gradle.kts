plugins {
    alias(libs.plugins.searchmaster.jvm.library)
}

dependencies {
    // Leitor JSON em streaming: o histórico do Takeout passa fácil de dezenas de MB.
    implementation(libs.gson)
    testImplementation(libs.junit)
}
