plugins {
    alias(libs.plugins.searchmaster.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "io.github.gzimbra.searchmaster.core.data"
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    api(projects.core.importer)
    api(projects.engine.api)
    api(libs.kotlinx.coroutines.android)
    // api: SearchMasterDatabase estende RoomDatabase e é criado no app.
    api(libs.room.runtime)
    ksp(libs.room.compiler)
}
