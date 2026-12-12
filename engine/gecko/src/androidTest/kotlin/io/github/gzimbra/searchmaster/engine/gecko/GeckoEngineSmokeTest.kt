package io.github.gzimbra.searchmaster.engine.gecko

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gzimbra.searchmaster.engine.EngineSession
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Fumaça do motor: sobe o GeckoRuntime real, abre sessão e carrega uma página local.
 * Roda em todo PR, inclusive os de atualização do GeckoView abertos pelo Dependabot.
 */
@RunWith(AndroidJUnit4::class)
class GeckoEngineSmokeTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test
    fun loadsPageAndReportsTitle() {
        lateinit var session: EngineSession
        instrumentation.runOnMainSync {
            session = GeckoBrowserEngine(instrumentation.targetContext).createSession()
            session.loadUrl("data:text/html,<html><head><title>smoke</title></head><body>ok</body></html>")
        }
        try {
            val state = runBlocking {
                withTimeout(TIMEOUT_MS) { session.state.first { it.title == "smoke" } }
            }
            assertEquals("smoke", state.title)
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
        const val TIMEOUT_MS = 60_000L
    }
}
