package io.github.gzimbra.searchmaster.architecture

import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.verify.assertFalse
import com.lemonappdev.konsist.api.verify.assertTrue
import org.junit.Test

/**
 * Regra central do plano: só engine:gecko e engine:adblock conhecem org.mozilla.geckoview.
 * Uma troca de versão do Gecko (a cada 2 semanas) deve ser problema de um módulo só.
 */
class EngineIsolationTest {
    private val enginePaths = listOf("/engine/gecko/", "/engine/adblock/")

    private val projectFiles = Konsist.scopeFromProject().files

    @Test
    fun onlyEngineModulesImportGeckoView() {
        projectFiles
            .filterNot { file -> enginePaths.any { file.path.contains(it) } }
            .assertFalse { file -> file.imports.any { it.name.startsWith("org.mozilla.geckoview") } }
    }

    @Test
    fun featureModulesDoNotDependOnEngineImplementation() {
        projectFiles
            .filter { it.path.contains("/feature/") }
            .assertFalse { file ->
                file.imports.any { it.name.startsWith("io.github.gzimbra.searchmaster.engine.gecko") }
            }
    }

    @Test
    fun engineApiStaysEngineAgnostic() {
        projectFiles
            .filter { it.path.contains("/engine/api/") }
            .assertTrue { file -> file.imports.none { it.name.startsWith("org.mozilla") } }
    }
}
