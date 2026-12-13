package io.github.gzimbra.searchmaster

import io.github.gzimbra.searchmaster.data.HistoryRepository
import io.github.gzimbra.searchmaster.feature.browser.GoogleSuggestions
import io.github.gzimbra.searchmaster.feature.browser.Suggestion
import io.github.gzimbra.searchmaster.feature.browser.SuggestionSource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first

private const val HISTORY_LIMIT = 2
private const val TOTAL_LIMIT = 8

/**
 * Até 2 páginas do histórico que batem com o texto, depois as sugestões do Google. As duas
 * consultas correm em paralelo; se a rede falhar, o histórico aparece sozinho.
 */
internal fun suggestionSource(google: GoogleSuggestions, history: HistoryRepository) = SuggestionSource { query ->
    coroutineScope {
        val remote = async { runCatching { google.fetch(query) }.getOrDefault(emptyList()) }
        val local = runCatching { history.recent(query, HISTORY_LIMIT).first() }.getOrDefault(emptyList())
            .distinctBy { it.url }
            .map { Suggestion(text = it.title.ifBlank { it.url }, url = it.url) }
        (local + remote.await().map { Suggestion(it) }).take(TOTAL_LIMIT)
    }
}
