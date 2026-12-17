package io.github.gzimbra.searchmaster

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import io.github.gzimbra.searchmaster.data.DownloadEntity
import io.github.gzimbra.searchmaster.data.DownloadRepository
import io.github.gzimbra.searchmaster.data.DownloadStatus
import io.github.gzimbra.searchmaster.engine.EngineDownload
import java.io.Closeable
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Downloads em escopo do app: girar a tela, trocar de app ou fechar a Activity não derruba o
 * arquivo pela metade (antes rodava no lifecycleScope da Activity). Cada download vira uma linha
 * no histórico, com progresso ao vivo, cancelamento e status final.
 */
class DownloadCenter(
    private val resolver: ContentResolver,
    private val repo: DownloadRepository,
    private val saver: DownloadSaver
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<Long, Running>()

    private class Running(val job: Job, val body: Closeable)

    /** Linhas "baixando" de uma execução anterior morreram com o processo. */
    private val ready: Job = scope.launch { runCatching { repo.failInterrupted() } }

    /** Resultado do download; null se falhou ou foi cancelado (o histórico já registra o motivo). */
    fun start(download: EngineDownload): Deferred<SavedFile?> {
        val result = CompletableDeferred<SavedFile?>()
        scope.launch { result.complete(download(download)) }
        return result
    }

    private suspend fun download(download: EngineDownload): SavedFile? {
        ready.join()
        val id = runCatching {
            repo.start(download.url, download.fileName, download.mimeType, download.contentLength)
        }.getOrNull()
        if (id == null) {
            runCatching { download.body.close() }
            return null
        }
        // Job próprio: cancelar ou falhar um download não derruba o escopo nem o app.
        val job = Job()
        jobs[id] = Running(job, download.body)
        val outcome = runCatching { withContext(job) { saver.save(download) { bytes -> repo.progress(id, bytes) } } }
        jobs.remove(id)
        job.complete()
        val saved = outcome.getOrNull()
        val error = outcome.exceptionOrNull()
        // Cancelar fecha o corpo: o read() solta IOException, não CancellationException.
        val status = when {
            saved != null -> DownloadStatus.Done
            job.isCancelled || error is CancellationException -> DownloadStatus.Canceled
            else -> DownloadStatus.Failed
        }
        val message = when (status) {
            DownloadStatus.Canceled -> "Cancelado"
            DownloadStatus.Failed -> error?.message ?: error?.javaClass?.simpleName ?: "Erro desconhecido"
            else -> null
        }
        finish(id, status, download.fileName, saved, message)
        return saved
    }

    /** Leitura de rede parada não vê o cancelamento: fechar o corpo destrava o read(). */
    fun cancel(id: Long) {
        val running = jobs[id] ?: return
        running.job.cancel()
        scope.launch { runCatching { running.body.close() } }
    }

    private suspend fun finish(id: Long, status: DownloadStatus, name: String, saved: SavedFile?, error: String?) =
        withContext(NonCancellable) {
            runCatching {
                val uri = saved?.uri?.toString().orEmpty()
                repo.finish(id, status, saved?.fileName ?: name, uri, saved?.bytes ?: 0, error)
            }
        }

    /** Tira do histórico; com [deleteFile] apaga também o arquivo de Downloads. */
    fun remove(item: DownloadEntity, deleteFile: Boolean) {
        cancel(item.id)
        scope.launch {
            if (deleteFile) item.fileUri.takeIf { it.isNotEmpty() }?.let { runCatching { deleteUri(Uri.parse(it)) } }
            runCatching { repo.remove(item.id) }
        }
    }

    fun clearFinished() {
        scope.launch { runCatching { repo.clearFinished() } }
    }

    /** O arquivo ainda existe? O usuário pode ter apagado pelo gerenciador de arquivos. */
    suspend fun exists(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (uri.scheme == "file") {
                File(uri.path.orEmpty()).exists()
            } else {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { it.moveToFirst() } == true
            }
        }.getOrDefault(false)
    }

    private fun deleteUri(uri: Uri) {
        if (uri.scheme == "file") File(uri.path.orEmpty()).delete() else resolver.delete(uri, null, null)
    }
}
