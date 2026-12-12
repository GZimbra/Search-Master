package io.github.gzimbra.searchmaster.importer

import java.net.URI

/**
 * Só http/https entram. Bookmarklets (`javascript:`), `chrome://`, `file:` e `data:` são
 * descartados: a barra de endereço também nunca os abre.
 */
internal object UrlRules {
    private const val MAX_URL_LENGTH = 8192
    private val webSchemes = setOf("http", "https")

    fun isImportable(url: String): Boolean = url.length <= MAX_URL_LENGTH && webUri(url) != null

    /** `https://user:x@Exemplo.com:443/login?a=1` → `https://exemplo.com`. Null se não for http(s). */
    fun origin(url: String): String? = webUri(url.trim())?.let { uri ->
        val scheme = uri.scheme.lowercase()
        val defaultPort = if (scheme == "https") HTTPS_PORT else HTTP_PORT
        val port = if (uri.port == -1 || uri.port == defaultPort) "" else ":${uri.port}"
        "$scheme://${uri.host.lowercase()}$port"
    }

    private fun webUri(url: String): URI? = runCatching { URI(url) }.getOrNull()
        ?.takeIf { it.scheme?.lowercase() in webSchemes && !it.host.isNullOrEmpty() }

    private const val HTTP_PORT = 80
    private const val HTTPS_PORT = 443
}
