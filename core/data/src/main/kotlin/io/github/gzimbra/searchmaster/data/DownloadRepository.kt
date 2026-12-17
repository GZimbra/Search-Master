package io.github.gzimbra.searchmaster.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

/** Linha do histórico com os bytes ao vivo (o banco só recebe o total no fim). */
data class DownloadItem(val entity: DownloadEntity, val bytes: Long) {
    val id: Long get() = entity.id
    val status: DownloadStatus get() = entity.status

    /** 0..1, ou null se o tamanho é desconhecido. */
    val fraction: Float?
        get() = entity.totalBytes.takeIf { it > 0 }?.let { (bytes.toFloat() / it).coerceIn(0f, 1f) }
}

/**
 * Histórico de downloads. Progresso fica em memória: gravar no banco a cada bloco de 64 KB
 * faria milhares de escritas por arquivo grande.
 */
class DownloadRepository(private val dao: DownloadDao) {
    private val live = MutableStateFlow<Map<Long, Long>>(emptyMap())

    val items: Flow<List<DownloadItem>> = combine(dao.observeRecent(LIMIT), live) { rows, bytes ->
        rows.map { DownloadItem(it, bytes[it.id] ?: it.downloadedBytes) }
    }

    suspend fun start(
        url: String,
        fileName: String,
        mimeType: String,
        totalBytes: Long,
        now: Long = System.currentTimeMillis()
    ): Long = dao.insert(
        DownloadEntity(url = url, fileName = fileName, mimeType = mimeType, totalBytes = totalBytes, startedAt = now)
    ).also { id -> live.update { it + (id to 0L) } }

    fun progress(id: Long, bytes: Long) = live.update { it + (id to bytes) }

    suspend fun finish(
        id: Long,
        status: DownloadStatus,
        fileName: String,
        fileUri: String,
        bytes: Long,
        error: String? = null,
        now: Long = System.currentTimeMillis()
    ) {
        dao.finish(id, status, fileName, fileUri, bytes, error, now)
        live.update { it - id }
    }

    suspend fun byId(id: Long): DownloadEntity? = dao.byId(id)

    suspend fun remove(id: Long) = dao.delete(id)

    suspend fun clearFinished() = dao.clearFinished()

    /** Na abertura do app: nada está baixando de verdade ainda. */
    suspend fun failInterrupted(now: Long = System.currentTimeMillis()) =
        dao.failRunning("Interrompido: o app foi fechado durante o download", now)

    private companion object {
        const val LIMIT = 300
    }
}
