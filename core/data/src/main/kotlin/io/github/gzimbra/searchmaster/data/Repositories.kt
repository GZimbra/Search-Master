package io.github.gzimbra.searchmaster.data

import io.github.gzimbra.searchmaster.engine.LoginStorage
import io.github.gzimbra.searchmaster.engine.StoredLogin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class BookmarkRepository(private val dao: BookmarkDao) {
    val all: Flow<List<BookmarkEntity>> = dao.observeAll()
    val count: Flow<Int> = dao.observeCount()

    /** Itens da barra de favoritos. */
    val bar: Flow<List<BookmarkEntity>> = dao.observeInFolders(BAR_FOLDERS, BAR_LIMIT)

    fun isBookmarked(url: String): Flow<Boolean> = dao.observeExists(url)

    /** Favorita [url] na raiz (aparece na barra) ou remove de todas as pastas se já existir. */
    suspend fun toggle(url: String, title: String, now: Long = System.currentTimeMillis()) {
        if (dao.deleteByUrl(url) > 0) return
        dao.insertAll(listOf(BookmarkEntity(title = title.ifBlank { url }, url = url, folder = "", addedAt = now)))
    }

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun clear() = dao.clear()

    internal suspend fun insertAll(items: List<BookmarkEntity>): Int = items.chunked(CHUNK).sumOf { chunk ->
        dao.insertAll(chunk).count { it != -1L }
    }

    companion object {
        /** Separador de unidade (U+001F): não aparece em nome de pasta, ao contrário de "/". */
        const val FOLDER_SEPARATOR = "\u001F"

        /** Raiz (favoritos do app) e o nome da barra do Chrome exportada, em pt e en. */
        private val BAR_FOLDERS = listOf("", "Barra de favoritos", "Bookmarks bar", "Bookmarks Bar", "Favorites bar")
        private const val BAR_LIMIT = 60
    }
}

class HistoryRepository(private val dao: HistoryDao) {
    val count: Flow<Int> = dao.observeCount()

    fun recent(query: String, limit: Int = DEFAULT_LIMIT): Flow<List<VisitEntity>> =
        if (query.isBlank()) dao.observeRecent(limit) else dao.search(query.trim(), limit)

    /** Visita de navegação normal. Recarregar a mesma URL em menos de 30 s não gera linha nova. */
    suspend fun record(url: String, title: String, now: Long = System.currentTimeMillis()) {
        val last = dao.latest()
        if (last != null && last.url == url && now - last.visitedAt < DEDUPE_WINDOW_MS) return
        dao.insertAll(listOf(VisitEntity(url = url, title = title, visitedAt = now)))
    }

    suspend fun clear() = dao.clear()

    internal suspend fun insertAll(items: List<VisitEntity>): Int = items.chunked(CHUNK).sumOf { chunk ->
        dao.insertAll(chunk).count { it != -1L }
    }

    private companion object {
        const val DEFAULT_LIMIT = 500
        const val DEDUPE_WINDOW_MS = 30_000L
    }
}

class LoginRepository(private val dao: LoginDao, private val cipher: LoginCipher) : LoginStorage {
    val summaries: Flow<List<LoginSummary>> = dao.observeSummaries()
    val count: Flow<Int> = dao.observeCount()

    override suspend fun loginsFor(domain: String): List<StoredLogin> = withContext(Dispatchers.IO) {
        dao.byHosts(candidateHosts(domain.lowercase())).mapNotNull { e ->
            // Linha adulterada ou chave perdida (reinstalação): ignora em vez de derrubar o preenchimento.
            runCatching { cipher.decrypt(LoginCipher.Sealed(e.iv, e.ciphertext), e.origin) }.getOrNull()
                ?.let { StoredLogin(e.id.toString(), e.origin, e.username, it) }
        }
    }

    suspend fun clear() = withContext(Dispatchers.IO) {
        dao.clear()
        cipher.destroyKey()
    }

    internal suspend fun upsertAll(items: List<LoginEntity>) = items.chunked(CHUNK).forEach { dao.upsertAll(it) }

    internal fun seal(origin: String, password: String) = cipher.encrypt(password, origin)

    internal companion object {
        /** `login.www.exemplo.com.br` → ele mesmo e cada domínio-pai com pelo menos 2 rótulos. */
        fun candidateHosts(host: String): List<String> {
            val labels = host.trimEnd('.').split('.')
            return (0..(labels.size - 2).coerceAtLeast(0)).map { labels.drop(it).joinToString(".") }
        }
    }
}

private const val CHUNK = 500
