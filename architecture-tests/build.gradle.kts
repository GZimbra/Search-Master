plugins {
    alias(libs.plugins.searchmaster.jvm.library)
}

dependencies {
    testImplementation(libs.konsist)
    testImplementation(libs.junit)
}

tasks.withType<Test>().configureEach {
    // Konsist lê o código-fonte do projeto inteiro; mudanças em qualquer módulo invalidam o teste.
    inputs.files(
        rootProject.fileTree(rootProject.projectDir) {
            include("**/src/**/*.kt")
            exclude("**/build/**")
        }
    ).withPathSensitivity(PathSensitivity.RELATIVE)
}
