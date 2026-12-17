package io.github.gzimbra.searchmaster.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** [folder] = caminho de pastas unido por [BookmarkRepository.FOLDER_SEPARATOR]; vazio = raiz. */
@Entity(tableName = "bookmarks", indices = [Index(value = ["folder", "url"], unique = true)])
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val url: String,
    val folder: String,
    @ColumnInfo(name = "added_at") val addedAt: Long
)

/**
 * Pasta criada pelo usuário na barra de favoritos. Os favoritos dela têm `folder = name`; a tabela
 * existe para a pasta continuar aparecendo vazia. Nome único sem diferenciar maiúsculas.
 */
@Entity(tableName = "bookmark_folders", indices = [Index(value = ["name"], unique = true)])
data class BookmarkFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

@Entity(
    tableName = "history",
    indices = [Index(value = ["url", "visited_at"], unique = true), Index("visited_at")]
)
data class VisitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    @ColumnInfo(name = "visited_at") val visitedAt: Long
)

/**
 * Senha cifrada com AES-256-GCM; a chave vive no Android Keystore e nunca sai do hardware
 * (TEE/StrongBox). [host] separado de [origin] para a busca por domínio usar índice.
 */
@Entity(tableName = "logins", indices = [Index(value = ["origin", "username"], unique = true), Index("host")])
class LoginEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val origin: String,
    val host: String,
    val username: String,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val iv: ByteArray,
    @ColumnInfo(typeAffinity = ColumnInfo.BLOB) val ciphertext: ByteArray,
    @ColumnInfo(name = "created_at") val createdAt: Long
)

/** Projeção sem a senha, para listar na UI. */
data class LoginSummary(val id: Long, val origin: String, val username: String)

enum class DownloadStatus { Running, Done, Failed, Canceled }

/**
 * Um download no histórico. [fileUri] (content:// do MediaStore ou file:// no Android 8–9) só é
 * gravado quando o arquivo termina; até lá fica vazio. [totalBytes] -1 = servidor não informou.
 */
@Entity(tableName = "downloads", indices = [Index("started_at")])
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "file_uri") val fileUri: String = "",
    @ColumnInfo(name = "total_bytes") val totalBytes: Long,
    @ColumnInfo(name = "downloaded_bytes") val downloadedBytes: Long = 0,
    val status: DownloadStatus = DownloadStatus.Running,
    val error: String? = null,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long? = null
)
