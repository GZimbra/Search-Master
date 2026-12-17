package io.github.gzimbra.searchmaster.engine.gecko

import android.util.Base64
import android.util.Log
import androidx.core.content.FileProvider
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
 * GeckoView quando servido por content:// (FileProvider), que é como o app abre .docx/.pptx/.md.
 * O script troca o título da página pelo nome do arquivo: título "Documento" = script não rodou.
 */
@RunWith(AndroidJUnit4::class)
class DocViewerGeckoTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @Test
    fun docViewerScriptRunsFromContentAndFileUris() {
        val template = context.assets.open("docviewer/docviewer.html").use { it.readBytes().toString(Charsets.UTF_8) }
        val markdown = "# Teste\n\nOlá **mundo**.\n".toByteArray()
        val big = ByteArray(BIG_BYTES) { (it % 26 + 'a'.code).toByte() }
        val cases = linkedMapOf(
            "content-csp" to contentUrl("a.html", page(template, "a.md", markdown)),
            "file-csp" to fileUrl("b.html", page(template, "b.md", markdown)),
            "content-sem-csp" to contentUrl("c.html", page(template.replace(CSP, ""), "c.md", markdown)),
            "content-script-minimo" to
                contentUrl("d.html", "<!DOCTYPE html><title>x</title><script>document.title='d.md'</script>"),
            "content-grande" to contentUrl("e.html", page(template, "e.md", big))
        )
        val expected = mapOf(
            "content-csp" to "a.md",
            "file-csp" to "b.md",
            "content-sem-csp" to "c.md",
            "content-script-minimo" to "d.md",
            "content-grande" to "e.md"
        )
        val results = cases.mapValues { (name, url) -> titleOf(url).also { Log.i(TAG, "$name $url -> $it") } }
        val failed = results.filter { (k, v) -> v != expected[k] }
        assertTrue("Script do visualizador não rodou: $results", failed.isEmpty())
    }

    private fun page(template: String, name: String, bytes: ByteArray): String {
        val payload = """{"name":"$name","data":"${Base64.encodeToString(bytes, Base64.NO_WRAP)}"}"""
        return template.replace("__SM_DOC__", payload)
    }

    private fun write(name: String, html: String): File =
        File(File(context.cacheDir, "docviewer").apply { mkdirs() }, name).apply { writeText(html) }

    private fun contentUrl(name: String, html: String): String =
        FileProvider.getUriForFile(context, "${context.packageName}.docviewer", write(name, html)).toString()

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
        val CSP = Regex("""<meta http-equiv="Content-Security-Policy"[^>]*>""")
    }
}
