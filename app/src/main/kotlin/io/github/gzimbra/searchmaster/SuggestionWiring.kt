package io.github.gzimbra.searchmaster

import io.github.gzimbra.searchmaster.common.BrowserPrefs
import io.github.gzimbra.searchmaster.data.BookmarkRepository
import io.github.gzimbra.searchmaster.data.HistoryRepository
import io.github.gzimbra.searchmaster.feature.browser.BarBookmark
import io.github.gzimbra.searchmaster.feature.browser.BarFolder
import io.github.gzimbra.searchmaster.feature.browser.BookmarksBarSource
import io.github.gzimbra.searchmaster.feature.browser.GoogleSuggestions
import io.github.gzimbra.searchmaster.feature.browser.Suggestion
import io.github.gzimbra.searchmaster.feature.browser.SuggestionSource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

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

/** Barra de favoritos sobre o banco e a preferência de exibição. */
internal fun bookmarksBarSource(bookmarks: BookmarkRepository, prefs: BrowserPrefs) = object : BookmarksBarSource {
    override val visible: StateFlow<Boolean> = prefs.showBookmarksBar

    override val items: Flow<List<BarBookmark>> = bookmarks.bar
        .map { list -> list.distinctBy { it.url }.map { BarBookmark(it.id, it.title, it.url) } }
        .distinctUntilChanged()

    override val folders: Flow<List<BarFolder>> = bookmarks.folders
        .map { list ->
            list.map { (folder, marks) ->
                BarFolder(folder.id, folder.name, marks.map { BarBookmark(it.id, it.title, it.url, folder.id) })
            }
        }
        .distinctUntilChanged()

    override fun isBookmarked(url: String): Flow<Boolean> = bookmarks.isBookmarked(url)

    override suspend fun toggle(url: String, title: String) = bookmarks.toggle(url, title)

    override suspend fun createFolder(name: String, moveBookmarkId: Long?): String? = userError {
        val folder = bookmarks.createFolder(name)
        if (moveBookmarkId != null) bookmarks.move(moveBookmarkId, folder.id)
    }

    override suspend fun renameFolder(id: Long, name: String): String? = userError { bookmarks.renameFolder(id, name) }

    override suspend fun deleteFolder(id: Long, keepBookmarks: Boolean) = bookmarks.deleteFolder(id, keepBookmarks)

    override suspend fun move(bookmarkId: Long, folderId: Long?) = bookmarks.move(bookmarkId, folderId)

    override suspend fun remove(bookmarkId: Long) = bookmarks.delete(bookmarkId)
}

/** Erro de validação vira mensagem para a UI; null = deu certo. */
private inline fun userError(block: () -> Unit): String? = try {
    block()
    null
} catch (e: IllegalArgumentException) {
    e.message
}
