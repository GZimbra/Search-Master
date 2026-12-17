package io.github.gzimbra.searchmaster

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.annotation.WorkerThread
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * Word, PowerPoint, ODT e Markdown: o GeckoView não exibe, então o arquivo é embutido (base64) numa
 * cópia de assets/docviewer/docviewer.html no cache do app e a aba abre essa página por file://.
 * content:// (FileProvider) não serve: o GeckoView exibe, mas não executa script nessas páginas
 * (tela preta; ver DocViewerGeckoTest). A renderização é JavaScript local; nada sai do aparelho.
 * A CSP da página só libera o script dela; em file:// cada arquivo tem origem própria.
 */
class DocumentViewer(private val context: Context) {
    private val dir get() = File(context.cacheDir, DIR).apply { mkdirs() }

    /** Nome exibido pelo provedor (Downloads, WhatsApp, Drive) ou o fim do caminho. */
    @WorkerThread
    fun displayName(uri: Uri): String? {
        if (uri.scheme == "content") {
            runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    /** Gera a página do documento e devolve a URL file:// para abrir numa aba. */
    @WorkerThread
    fun render(source: Uri, name: String?): String {
        val fileName = (name ?: displayName(source) ?: "documento").replace(UNSAFE, "_").take(MAX_NAME)
        val bytes = open(source).use { readLimited(it) }
        return render(bytes, fileName)
    }

    @WorkerThread
    fun render(bytes: ByteArray, fileName: String): String {
        cleanup()
        val payload = buildString(bytes.size * 4 / 3 + 256) {
            append("""{"name":""").append(jsonString(fileName)).append(""","data":"""")
            append(Base64.encodeToString(bytes, Base64.NO_WRAP))
            append("\"}")
        }
        val template = context.assets.open(TEMPLATE).use { it.readBytes().toString(Charsets.UTF_8) }
        val at = template.indexOf(PLACEHOLDER)
        check(at >= 0) { "docviewer.html sem marcador" }
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).take(6).joinToString("") { "%02x".format(it) }
        val target = File(dir, "${fileName.substringBeforeLast('.')}-$digest.html")
        target.bufferedWriter().use {
            it.write(template, 0, at)
            it.write(payload)
            it.write(template, at + PLACEHOLDER.length, template.length - at - PLACEHOLDER.length)
        }
        return Uri.fromFile(target).toString()
    }

    private fun open(uri: Uri): InputStream = when (uri.scheme) {
        "file" -> File(requireNotNull(uri.path)).inputStream()
        else -> context.contentResolver.openInputStream(uri) ?: throw IOException("Sem acesso a $uri")
    }

    private fun readLimited(input: InputStream): ByteArray {
        val buffer = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            buffer.write(chunk, 0, n)
            if (buffer.size() > MAX_BYTES) throw IOException("Arquivo maior que $MAX_MB MB")
        }
        return buffer.toByteArray()
    }

    /** Páginas antigas saem do cache; a aba restaurada de uma semana atrás reabre do arquivo original. */
    private fun cleanup() {
        val limit = System.currentTimeMillis() - KEEP_MS
        dir.listFiles()?.filter { it.lastModified() < limit }?.forEach { it.delete() }
    }

    private fun jsonString(s: String): String = buildString {
        append('"')
        for (c in s) {
            when {
                c == '"' -> append("\\\"")

                c == '\\' -> append("\\\\")

                // "<" escapado: o nome não fecha o <script> que guarda o JSON.
                c < ' ' || c == '<' || c == '>' || c == '&' || c == '\u2028' || c == '\u2029' ->
                    append("\\u%04x".format(c.code))

                else -> append(c)
            }
        }
        append('"')
    }

    private companion object {
        const val DIR = "docviewer"
        const val TEMPLATE = "docviewer/docviewer.html"
        const val PLACEHOLDER = "__SM_DOC__"
        const val MAX_MB = 80L
        const val MAX_BYTES = MAX_MB * 1024 * 1024
        const val MAX_NAME = 100
        const val KEEP_MS = 7L * 24 * 60 * 60 * 1000
        val UNSAFE = Regex("""[\\/:*?"<>|\u0000-\u001f]""")
    }
}
