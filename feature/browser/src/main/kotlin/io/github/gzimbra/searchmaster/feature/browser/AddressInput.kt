package io.github.gzimbra.searchmaster.feature.browser

import java.net.URLEncoder

/**
 * Converte o que o usuário digitou em URL carregável: URL explícita, host sem esquema
 * (vira https) ou termo de busca. Esquemas perigosos (javascript:, file:, data:) nunca
 * saem da barra de endereço.
 */
object AddressInput {
    const val DEFAULT_SEARCH_TEMPLATE = "https://www.google.com/search?q={searchTerms}"

    private val allowedSchemes = setOf("http", "https", "about")
    private val schemeRegex = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*):")
    private val hostRegex = Regex("""^(localhost|[\w-]+(\.[\w-]+)+|\[[0-9a-fA-F:]+])(:\d{1,5})?(/.*)?$""")

    fun toUrl(raw: String, searchTemplate: String = DEFAULT_SEARCH_TEMPLATE): String {
        val input = raw.trim()
        if (input.isEmpty()) return "about:blank"
        val scheme = schemeRegex.find(input)?.groupValues?.get(1)?.lowercase()
        return when {
            scheme in allowedSchemes && !input.contains(' ') -> input
            !input.contains(' ') && hostRegex.matches(input) -> "https://$input"
            else -> search(input, searchTemplate)
        }
    }

    private fun search(terms: String, template: String): String =
        template.replace("{searchTerms}", URLEncoder.encode(terms, Charsets.UTF_8.name()))
}
