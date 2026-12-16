package io.github.gzimbra.searchmaster.engine.gecko

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gzimbra.searchmaster.engine.EngineSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fumaça do motor: sobe o GeckoRuntime real, abre sessão e carrega uma página HTTPS.
 * Página local via data: não serve: o Gecko bloqueia navegação top-level para data:.
 * Roda em todo PR, inclusive os de atualização do GeckoView abertos pelo Dependabot.
 */
@RunWith(AndroidJUnit4::class)
class GeckoEngineSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun loadsHttpsPageAndReportsState() {
        lateinit var session: EngineSession
        instrumentation.runOnMainSync {
            session = GeckoBrowserEngine(instrumentation.targetContext).createSession()
            session.loadUrl(URL)
        }
        try {
            val state = runBlocking {
                withTimeoutOrNull(TIMEOUT_MS) {
                    session.state.first { !it.isLoading && it.progress == 100 && it.title.isNotEmpty() }
                }
            } ?: throw AssertionError("Página não carregou em ${TIMEOUT_MS}ms. Último estado: ${session.state.value}")
            assertTrue(state.url, state.url.startsWith(URL))
            assertTrue("conexão deveria ser segura", state.isSecure)
            assertEquals("Example Domain", state.title)
        } finally {
            instrumentation.runOnMainSync { session.close() }
        }
    }

    @Test
    fun runtimeIsSingleton() {
        instrumentation.runOnMainSync {
            val ctx = instrumentation.targetContext
            check(GeckoRuntimeProvider.get(ctx) === GeckoRuntimeProvider.get(ctx))
        }
    }

    private companion object {
        const val URL = "https://example.com/"
        const val TIMEOUT_MS = 90_000L
    }
}
