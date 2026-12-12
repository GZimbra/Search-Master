package io.github.gzimbra.searchmaster.common

import java.net.URI

/** Formatação de URL para exibição. Nunca usar o resultado para navegar. */
object UrlDisplay {
    const val HOME_URL = "about:blank"

    fun isHome(url: String): Boolean = url.isBlank() || url == HOME_URL

    /** Host sem "www." (ex.: "pt.wikipedia.org"); URL crua se não houver host. */
    fun host(url: String): String {
        if (isHome(url)) return ""
        val host = runCatching { URI(url).host }.getOrNull()
        return host?.removePrefix("www.") ?: url
    }

    /** Primeira letra do host, para o monograma da aba. */
    fun monogram(url: String): String = host(url).firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"
}
