package io.github.gzimbra.searchmaster.common

import java.net.URI
import java.net.URLDecoder

/** Formatação de URL para exibição. Nunca usar o resultado para navegar. */
object UrlDisplay {
    const val HOME_URL = "about:blank"

    fun isHome(url: String): Boolean = url.isBlank() || url == HOME_URL

    /** Host sem "www." (ex.: "pt.wikipedia.org"); URL crua se não houver host. */
    fun host(url: String): String = when {
        isHome(url) -> ""
        isLocalFile(url) -> fileName(url)
        else -> runCatching { URI(url).host }.getOrNull()?.removePrefix("www.") ?: url
    }

    /** Arquivo do aparelho (content:// de outro app ou do seletor, file://). */
    fun isLocalFile(url: String): Boolean = url.startsWith("content://") || url.startsWith("file://")

    /** Nome do arquivo no fim do caminho, decodificado ("…%2FRelatorio.pdf" → "Relatorio.pdf"). */
    private fun fileName(url: String): String {
        val path = url.substringBefore('?').substringBefore('#')
        val decoded = runCatching { URLDecoder.decode(path.replace("+", "%2B"), Charsets.UTF_8.name()) }
            .getOrDefault(path)
        return decoded.trimEnd('/').substringAfterLast('/').substringAfterLast(':').ifBlank { "Arquivo" }
    }

    /** Primeira letra do host, para o monograma da aba. */
    fun monogram(url: String): String = host(url).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"
}
