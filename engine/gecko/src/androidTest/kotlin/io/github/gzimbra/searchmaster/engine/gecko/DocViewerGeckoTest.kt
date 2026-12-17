package io.github.gzimbra.searchmaster.engine.gecko

import android.util.Base64
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.gzimbra.searchmaster.engine.EngineSession
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * O visualizador de documentos (assets/docviewer/docviewer.html do app) precisa rodar o script no
 * GeckoView. O app grava a página no cache e abre por file://. Por content:// (FileProvider) o
 * GeckoView não executa nem um script mínimo (tela preta no build 60), por isso o teste fixa file://.
 * O script troca o título da página pelo nome do arquivo: título "Documento" = script não rodou.
 */
@RunWith(AndroidJUnit4::class)
class DocViewerGeckoTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test
    fun docViewerScriptRunsFromFileUri() {
        val template = context.assets.open("docviewer/docviewer.html").use { it.readBytes().toString(Charsets.UTF_8) }
        val markdown = "# Teste\n\nOlá **mundo**.\n".toByteArray()
        val big = ByteArray(BIG_BYTES) { (it % 26 + 'a'.code).toByte() }
        val cases = linkedMapOf(
            "a.md" to fileUrl("a.html", page(template, "a.md", markdown)),
            "grande.md" to fileUrl("b.html", page(template, "grande.md", big))
        )
        val results = cases.mapValues { (name, url) -> titleOf(url).also { Log.i(TAG, "$name $url -> $it") } }
        val failed = results.filter { (name, title) -> title != name }
        assertTrue("Script do visualizador não rodou: $results", failed.isEmpty())
    }

    private fun page(template: String, name: String, bytes: ByteArray): String {
        val payload = """{"name":"$name","data":"${Base64.encodeToString(bytes, Base64.NO_WRAP)}"}"""
        return template.replace("__SM_DOC__", payload)
    }

    private fun write(name: String, html: String): File =
        File(File(context.cacheDir, "docviewer").apply { mkdirs() }, name).apply { writeText(html) }

    private fun fileUrl(name: String, html: String): String = "file://" + write(name, html).absolutePath

    private fun titleOf(url: String): String {
        lateinit var session: EngineSession
        instrumentation.runOnMainSync {
            session = GeckoBrowserEngine(context).createSession()
            session.loadUrl(url)
        }
        return try {
            runBlocking {
                withTimeoutOrNull(TIMEOUT_MS) {
                    session.state.first { it.title.endsWith(".md") }
                }?.title ?: "timeout(${session.state.value.title}|${session.state.value.url})"
            }
        } finally {
            instrumentation.runOnMainSync { session.close() }
        }
    }

    private companion object {
        const val TAG = "DocViewerGeckoTest"
        const val TIMEOUT_MS = 30_000L
        const val BIG_BYTES = 3 * 1024 * 1024
    }
}
