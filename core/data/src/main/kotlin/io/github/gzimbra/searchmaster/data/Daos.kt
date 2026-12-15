package io.github.gzimbra.searchmaster.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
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
