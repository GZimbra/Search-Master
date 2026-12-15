package io.github.gzimbra.searchmaster.engine

import java.net.URI
import java.net.URLDecoder

/** Nome de arquivo de um download: Content-Disposition, senão o fim da URL, sempre com extensão. */
object DownloadNames {
    private val extendedName = Regex("""filename\*\s*=\s*([^']*)'[^']*'([^;]+)""", RegexOption.IGNORE_CASE)
    private val plainName = Regex("""filename\s*=\s*("([^"]*)"|[^;]+)""", RegexOption.IGNORE_CASE)
    private val unsafe = Regex("""[\\/:*?"<>|\u0000-\u001f]""")
    private const val MAX_LENGTH = 120

    private val extensions = mapOf(
        "application/pdf" to "pdf",
        "application/x-pdf" to "pdf",
        "text/html" to "html",
        "application/xhtml+xml" to "xhtml",
        "text/plain" to "txt",
        "image/svg+xml" to "svg",
        "image/png" to "png",
        "image/jpeg" to "jpg",
        "application/zip" to "zip"
    )

    fun fileName(url: String, mimeType: String, contentDisposition: String?): String {
        val raw = contentDisposition?.let(::fromDisposition)?.takeIf { it.isNotBlank() }
            ?: fromUrl(url)?.takeIf { it.isNotBlank() }
            ?: "download"
        val clean = raw.replace(unsafe, "_").trim().trimStart('.').take(MAX_LENGTH).ifBlank { "download" }
        val ext = extensions[baseType(mimeType)] ?: return clean
        return if (clean.substringAfterLast('.', "").isEmpty()) "$clean.$ext" else clean
    }

    /** "application/pdf; charset=x" → "application/pdf". */
    fun baseType(mimeType: String): String = mimeType.substringBefore(';').trim().lowercase()

    fun isPdf(mimeType: String, fileName: String): Boolean =
        baseType(mimeType).let { it == "application/pdf" || it == "application/x-pdf" } ||
            fileName.endsWith(".pdf", ignoreCase = true)

    private fun fromDisposition(header: String): String? {
        val extended = extendedName.find(header)?.let { m ->
            val charset = m.groupValues[1].ifBlank { "UTF-8" }
            runCatching { URLDecoder.decode(m.groupValues[2].trim(), charset) }.getOrNull()
        }
        return extended ?: plainName.find(header)?.let { m ->
            m.groupValues[2].ifEmpty { m.groupValues[1] }.trim().trim('"')
        }
    }

    private fun fromUrl(url: String): String? = runCatching {
        URI(url).path?.substringAfterLast('/')?.let { URLDecoder.decode(it, Charsets.UTF_8.name()) }
    }.getOrNull()
}
