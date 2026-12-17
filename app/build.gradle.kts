plugins {
    alias(libs.plugins.searchmaster.android.application)
    alias(libs.plugins.searchmaster.android.compose)
}

/**
 * Assinatura de release vem de variáveis de ambiente (GitHub Secrets no CI).
 * Sem elas o release é assinado com a chave de debug: instala para teste, mas NÃO serve para
 * publicar (chave pública conhecida, e trocar de chave depois exige desinstalar o app).
 */
val releaseKeystore: String? = System.getenv("SM_KEYSTORE_FILE")

android {
    namespace = "io.github.gzimbra.searchmaster"

    defaultConfig {
        applicationId = "io.github.gzimbra.searchmaster"
        // Cresce a cada execução do CI: o Android só instala por cima com versionCode >= ao instalado.
        // +100: APKs avulsos chegaram ao build 60 antes do contador do CI; sem a folga, o CI geraria
        // versões menores que a instalada e o Android recusaria a atualização.
        versionCode = 100 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
        versionName = "0.1.0"
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("SM_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("SM_KEY_ALIAS")
                keyPassword = System.getenv("SM_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            // Só arm64 por padrão: cada ABI extra é outro APK de ~60–80 MB.
            ndk { abiFilters += "arm64-v8a" }
        }
        debug {
            applicationIdSuffix = ".debug"
            // x86_64 para o emulador do CI.
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
    }

    buildFeatures { buildConfig = true }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        // Distribuição por APK direto: libs nativas comprimidas (libxul sai de ~156 MB para ~60 MB no download).
        // Na Play Store (AAB) o padrão sem compressão é melhor; rever na v1.0.
        jniLibs.useLegacyPackaging = true
    }
}

dependencies {
    implementation(projects.core.common)
    implementation(projects.core.designsystem)
    implementation(projects.engine.api)
    implementation(projects.engine.gecko)
    implementation(projects.feature.browser)
    implementation(projects.feature.tabs)
    implementation(projects.feature.settings)
    implementation(projects.feature.library)
    implementation(projects.core.data)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
}
