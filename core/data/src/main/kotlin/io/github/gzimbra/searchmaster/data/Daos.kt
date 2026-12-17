package io.github.gzimbra.searchmaster.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks ORDER BY folder, id")
    fun observeAll(): Flow<List<BookmarkEntity>>

    @Query("SELECT COUNT(*) FROM bookmarks")
    fun observeCount(): Flow<Int>

    /**
     * Barra de favoritos: os adicionados no app (raiz) e os da barra do Chrome importada, na
     * ordem em que entraram.
     */
    @Query("SELECT * FROM bookmarks WHERE folder IN (:folders) ORDER BY id LIMIT :limit")
    fun observeInFolders(folders: List<String>, limit: Int): Flow<List<BookmarkEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM bookmarks WHERE url = :url)")
    fun observeExists(url: String): Flow<Boolean>

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteByUrl(url: String): Int

    /** Reimportar o mesmo arquivo não duplica: (pasta, url) é único. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<BookmarkEntity>): List<Long>

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM bookmarks")
    suspend fun clear()

    /** Favoritos das pastas criadas pelo usuário, em ordem de entrada. */
    @Query("SELECT * FROM bookmarks WHERE folder IN (SELECT name FROM bookmark_folders) ORDER BY id")
    fun observeInUserFolders(): Flow<List<BookmarkEntity>>
}

@Dao
interface BookmarkFolderDao {
    @Query("SELECT * FROM bookmark_folders ORDER BY created_at, id")
    fun observeAll(): Flow<List<BookmarkFolderEntity>>

    @Query("SELECT * FROM bookmark_folders WHERE id = :id")
    suspend fun byId(id: Long): BookmarkFolderEntity?

    /** Comparação sem maiúsculas fica no Kotlin: NOCASE do SQLite só vale para ASCII ("Á" ≠ "á"). */
    @Query("SELECT name FROM bookmark_folders WHERE id <> :exceptId")
    suspend fun namesExcept(exceptId: Long): List<String>

    /** -1 se o nome já existe (índice único, sem diferenciar maiúsculas). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(folder: BookmarkFolderEntity): Long

    @Query("DELETE FROM bookmark_folders")
    suspend fun clear()
}

/** Mudanças que mexem em pasta e favoritos juntos, cada uma numa transação. */
@Dao
interface BookmarkFolderOpsDao {
    @Query("UPDATE bookmark_folders SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM bookmark_folders WHERE id = :id")
    suspend fun delete(id: Long)

    /** Move o conteúdo de uma pasta; duplicata (mesma URL já no destino) fica para trás. */
    @Query("UPDATE OR IGNORE bookmarks SET folder = :to WHERE folder = :from")
    suspend fun moveContents(from: String, to: String)

    @Query("DELETE FROM bookmarks WHERE folder = :folder")
    suspend fun deleteContents(folder: String)

    @Query("UPDATE OR IGNORE bookmarks SET folder = :folder WHERE id = :id")
    suspend fun moveBookmark(id: Long, folder: String)

    /** Remove a cópia de origem que sobrou quando o destino já tinha a URL. */
    @Query("DELETE FROM bookmarks WHERE id = :id AND folder <> :folder")
    suspend fun dropIfNotIn(id: Long, folder: String)

    @Transaction
    suspend fun renameWithContents(folder: BookmarkFolderEntity, newName: String) {
        rename(folder.id, newName)
        moveContents(folder.name, newName)
        if (folder.name != newName) deleteContents(folder.name)
    }

    @Transaction
    suspend fun deleteFolder(folder: BookmarkFolderEntity, keepBookmarks: Boolean) {
        if (keepBookmarks) moveContents(folder.name, "")
        deleteContents(folder.name)
        delete(folder.id)
    }

    @Transaction
    suspend fun move(bookmarkId: Long, folder: String) {
        moveBookmark(bookmarkId, folder)
        dropIfNotIn(bookmarkId, folder)
    }
}

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY visited_at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<VisitEntity>>

    @Query(
        "SELECT * FROM history WHERE url LIKE '%' || :q || '%' OR title LIKE '%' || :q || '%' " +
            "ORDER BY visited_at DESC LIMIT :limit"
    )
    fun search(q: String, limit: Int): Flow<List<VisitEntity>>

    @Query("SELECT COUNT(*) FROM history")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(items: List<VisitEntity>): List<Long>

    @Query("SELECT * FROM history ORDER BY visited_at DESC LIMIT 1")
    suspend fun latest(): VisitEntity?

    @Query("DELETE FROM history")
    suspend fun clear()
}

@Dao
interface LoginDao {
    @Query("SELECT id, origin, username FROM logins ORDER BY origin, username")
    fun observeSummaries(): Flow<List<LoginSummary>>

    @Query("SELECT COUNT(*) FROM logins")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM logins WHERE host IN (:hosts)")
    suspend fun byHosts(hosts: List<String>): List<LoginEntity>

    /** Reimportar substitui a senha do mesmo (origem, usuário): o CSV mais novo vence. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<LoginEntity>)

    @Query("DELETE FROM logins")
    suspend fun clear()
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads ORDER BY started_at DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id")
    suspend fun byId(id: Long): DownloadEntity?

    @Insert
    suspend fun insert(item: DownloadEntity): Long

    @Query(
        "UPDATE downloads SET status = :status, file_name = :fileName, file_uri = :fileUri, " +
            "downloaded_bytes = :bytes, error = :error, finished_at = :finishedAt WHERE id = :id"
    )
    suspend fun finish(
        id: Long,
        status: DownloadStatus,
        fileName: String,
        fileUri: String,
        bytes: Long,
        error: String?,
        finishedAt: Long
    )

    /** Processo morreu no meio (app fechado pelo sistema): o que estava baixando não volta. */
    @Query(
        "UPDATE downloads SET status = 'Failed', error = :reason, finished_at = :now WHERE status = 'Running'"
    )
    suspend fun failRunning(reason: String, now: Long)

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM downloads WHERE status <> 'Running'")
    suspend fun clearFinished()
}
