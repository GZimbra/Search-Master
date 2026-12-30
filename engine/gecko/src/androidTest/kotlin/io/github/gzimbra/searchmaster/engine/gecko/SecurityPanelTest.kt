package io.github.gzimbra.searchmaster.engine.gecko

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gzimbra.searchmaster.engine.EngineDownload
import io.github.gzimbra.searchmaster.engine.EngineHost
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.ExtensionPrompt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Painel de segurança no Gecko real. A página diag.html (só no APK de teste) chama os mesmos comandos
 * da tela e escreve "ok" ou o passo que falhou no título.
 */
@RunWith(AndroidJUnit4::class)
class SecurityPanelTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val engine = GeckoBrowserEngine(instrumentation.targetContext)
    private val prompts = mutableListOf<ExtensionPrompt>()

    @Test
    fun collectsTrafficAndAnswersCommands() = runBlocking {
        val panel = checkNotNull(withContext(Dispatchers.Main) { engine.securityPanelUrl("") }) { "painel não carregou" }
        val site = open("https://example.com/")
        try {
            withTimeoutOrNull(TIMEOUT_MS) { site.state.first { it.title == "Example Domain" && !it.isLoading } }
            assertEquals("ok", titleOf(panel.substringBefore("panel.html") + "diag.html"))
            assertTrue("a tela não abriu", titleOf(panel, "Painel").startsWith("Painel"))
        } finally {
            close(site)
        }
    }

    @Test
    fun installsMozillaExtensionAfterConfirmation() = runBlocking {
        engine.host = ConfirmingHost(prompts)
        val panel = checkNotNull(withContext(Dispatchers.Main) { engine.securityPanelUrl("") }) { "painel não carregou" }
        assertEquals("ok", titleOf(panel.substringBefore("panel.html") + "diag.html#ext"))
        assertEquals("uBlock Origin", prompts.single().name)
        assertTrue(prompts.single().permissions.first().contains("todos os sites"))
    }

    private suspend fun open(url: String): EngineSession = withContext(Dispatchers.Main) {
        engine.createSession().also { it.loadUrl(url) }
    }

    private suspend fun close(session: EngineSession) = withContext(Dispatchers.Main) { session.close() }

    private suspend fun titleOf(url: String, prefix: String? = null): String {
        val session = open(url)
        val done = { title: String -> if (prefix != null) title.startsWith(prefix) else title.matches(RESULT) }
        val title = withTimeoutOrNull(TIMEOUT_MS) { session.state.first { done(it.title) } }?.title
        val last = session.state.value
        close(session)
        return title ?: "tempo esgotado em ${last.url} (${last.title})"
    }

    /** O papel do usuário que toca em "Instalar". */
    private class ConfirmingHost(private val prompts: MutableList<ExtensionPrompt>) : EngineHost {
        override fun onNewWindow(opener: EngineSession, session: EngineSession) = false

        override fun onExternalUri(uri: String) = false

        override fun onDownload(opener: EngineSession, download: EngineDownload) = download.body.close()

        override suspend fun pickFiles(mimeTypes: List<String>, multiple: Boolean): List<String>? = null

        override suspend fun confirmExtension(prompt: ExtensionPrompt): Boolean = prompts.add(prompt)
    }

    private companion object {
        const val TIMEOUT_MS = 90_000L
        val RESULT = Regex("ok|FALHA.*")
    }
}
