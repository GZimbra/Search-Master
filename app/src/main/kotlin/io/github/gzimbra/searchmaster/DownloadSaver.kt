package io.github.gzimbra.searchmaster

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import io.github.gzimbra.searchmaster.engine.DownloadNames
import io.github.gzimbra.searchmaster.engine.EngineDownload
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Arquivo gravado: URI que o motor e outros apps abrem, nome final (o sistema pode pôr " (1)") e bytes. */
class SavedFile(val uri: Uri, val fileName: String, val bytes: Long)

/**
 * Grava downloads na pasta Downloads pública (Android 10+, via MediaStore, sem permissão) ou na
 * pasta de downloads do app (Android 8–9). Cancelar a coroutine apaga o arquivo pela metade.
 */
class DownloadSaver(private val context: Context) {
    /** Bloqueante: chamar em Dispatchers.IO. [onProgress] recebe bytes gravados, no máximo a cada ~250 ms. */
    suspend fun save(download: EngineDownload, onProgress: (Long) -> Unit): SavedFile = download.body.use { body ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveToMediaStore(download, body, onProgress)
        } else {
            saveToAppDir(download, body, onProgress)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun saveToMediaStore(
        download: EngineDownload,
        body: InputStream,
        onProgress: (Long) -> Unit
    ): SavedFile {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, download.fileName)
            put(MediaStore.Downloads.MIME_TYPE, DownloadNames.baseType(download.mimeType))
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("o sistema recusou criar ${download.fileName} em Downloads")
        val bytes = try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("sem acesso de escrita em Downloads")
            out.use { copy(body, it, onProgress) }.also {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            }
        } catch (e: Throwable) {
            // Falha ou cancelamento: arquivo pela metade não fica em Downloads.
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
        return SavedFile(uri, displayName(uri) ?: download.fileName, bytes)
    }

    private suspend fun saveToAppDir(
        download: EngineDownload,
        body: InputStream,
        onProgress: (Long) -> Unit
    ): SavedFile {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(context.filesDir, "downloads")
        dir.mkdirs()
        val target = uniqueFile(dir, download.fileName)
        val bytes = try {
            target.outputStream().use { copy(body, it, onProgress) }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
        return SavedFile(Uri.fromFile(target), target.name, bytes)
    }

    private suspend fun copy(input: InputStream, output: OutputStream, onProgress: (Long) -> Unit): Long {
        val context = currentCoroutineContext()
        val buffer = ByteArray(BUFFER)
        var total = 0L
        var lastReport = 0L
        while (true) {
            context.ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            output.write(buffer, 0, n)
            total += n
            val now = System.nanoTime()
            if (now - lastReport > REPORT_NS) {
                lastReport = now
                onProgress(total)
            }
        }
        output.flush()
        onProgress(total)
        return total
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()

    private fun uniqueFile(dir: File, name: String): File {
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        var candidate = File(dir, name)
        var n = 1
        while (candidate.exists()) candidate = File(dir, "$base (${n++})$ext")
        return candidate
    }

    private companion object {
        const val BUFFER = 64 * 1024
        const val REPORT_NS = 250_000_000L
    }
}
