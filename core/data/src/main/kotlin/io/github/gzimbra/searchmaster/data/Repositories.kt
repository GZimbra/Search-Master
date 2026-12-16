package io.github.gzimbra.searchmaster.data

import io.github.gzimbra.searchmaster.engine.LoginStorage
import io.github.gzimbra.searchmaster.engine.StoredLogin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

class BookmarkRepository(
    private val dao: BookmarkDao,
    private val folderDao: BookmarkFolderDao,
    private val ops: BookmarkFolderOpsDao
) {
    val all: Flow<List<BookmarkEntity>> = dao.observeAll()
    val count: Flow<Int> = dao.observeCount()

    /** Itens soltos da barra de favoritos. */
    val bar: Flow<List<BookmarkEntity>> = dao.observeInFolders(BAR_FOLDERS, BAR_LIMIT)

    /** Pastas da barra, em ordem de criação, e os favoritos de cada uma. */
    val folders: Flow<List<Pair<BookmarkFolderEntity, List<BookmarkEntity>>>> =
        combine(folderDao.observeAll(), dao.observeInUserFolders()) { folders, marks ->
            val byFolder = marks.groupBy { it.folder }
            folders.map { it to byFolder[it.name].orEmpty() }
        }

    /** Cria a pasta. Lança [IllegalArgumentException] com mensagem para o usuário se o nome não servir. */
    suspend fun createFolder(name: String, now: Long = System.currentTimeMillis()): BookmarkFolderEntity {
        val clean = validName(name)
        require(!nameTaken(clean, exceptId = 0)) { "Já existe uma pasta \"$clean\"." }
        val id = folderDao.insert(BookmarkFolderEntity(name = clean, createdAt = now))
        require(id != -1L) { "Já existe uma pasta \"$clean\"." }
        return BookmarkFolderEntity(id, clean, now)
    }

    /** Renomeia levando os favoritos junto. */
    suspend fun renameFolder(id: Long, name: String) {
        val clean = validName(name)
        val folder = folderDao.byId(id) ?: return
        if (folder.name == clean) return
        require(!nameTaken(clean, exceptId = id)) { "Já existe uma pasta \"$clean\"." }
        ops.renameWithContents(folder, clean)
    }

    /** [keepBookmarks]: os favoritos voltam soltos para a barra; senão são apagados. */
    suspend fun deleteFolder(id: Long, keepBookmarks: Boolean) {
        val folder = folderDao.byId(id) ?: return
        ops.deleteFolder(folder, keepBookmarks)
    }

    private suspend fun nameTaken(name: String, exceptId: Long): Boolean =
        folderDao.namesExcept(exceptId).any { it.equals(name, ignoreCase = true) }

    private fun validName(name: String): String {
        val clean = requireNotNull(cleanFolderName(name)) { "Digite um nome para a pasta." }
        // Nomes da barra importada do Chrome já aparecem soltos na barra.
        require(BAR_FOLDERS.none { it.equals(clean, ignoreCase = true) }) { "Esse nome é reservado. Escolha outro." }
        return clean
    }

    /** Move o favorito para a pasta [folderId] (null = solto na barra). */
    suspend fun move(bookmarkId: Long, folderId: Long?) {
        val target = if (folderId == null) "" else folderDao.byId(folderId)?.name ?: return
        ops.move(bookmarkId, target)
    }

    fun isBookmarked(url: String): Flow<Boolean> = dao.observeExists(url)

    /** Favorita [url] na raiz (aparece na barra) ou remove de todas as pastas se já existir. */
    suspend fun toggle(url: String, title: String, now: Long = System.currentTimeMillis()) {
        if (dao.deleteByUrl(url) > 0) return
        dao.insertAll(listOf(BookmarkEntity(title = title.ifBlank { url }, url = url, folder = "", addedAt = now)))
    }

    suspend fun delete(id: Long) = dao.delete(id)

    /** Apaga favoritos e pastas. */
    suspend fun clear() {
        dao.clear()
        folderDao.clear()
    }

    internal suspend fun insertAll(items: List<BookmarkEntity>): Int = items.chunked(CHUNK).sumOf { chunk ->
        dao.insertAll(chunk).count { it != -1L }
    }

    companion object {
        /** Separador de unidade (U+001F): não aparece em nome de pasta, ao contrário de "/". */
        const val FOLDER_SEPARATOR = "\u001F"

        /** Raiz (favoritos do app) e o nome da barra do Chrome exportada, em pt e en. */
        private val BAR_FOLDERS = listOf("", "Barra de favoritos", "Bookmarks bar", "Bookmarks Bar", "Favorites bar")
        private const val BAR_LIMIT = 60
        const val MAX_FOLDER_NAME = 40

        /** Espaços colapsados, sem separador interno, até [MAX_FOLDER_NAME]. Null = vazio. */
        fun cleanFolderName(name: String): String? = name
            .replace(FOLDER_SEPARATOR, " ")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .joinToString(" ")
            .take(MAX_FOLDER_NAME)
            .trimEnd()
            .ifEmpty { null }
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
