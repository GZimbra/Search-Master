package io.github.gzimbra.searchmaster

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.annotation.WorkerThread
import io.github.gzimbra.searchmaster.engine.DownloadNames
import io.github.gzimbra.searchmaster.engine.EngineDownload
import java.io.File
import java.io.IOException

/**
 * Grava downloads na pasta Downloads pública (Android 10+, via MediaStore, sem permissão) ou na
 * pasta de downloads do app (Android 8–9). Devolve a URI que o motor e outros apps conseguem abrir.
 */
class DownloadSaver(private val context: Context) {
    @WorkerThread
    fun save(download: EngineDownload): Uri = download.body.use { body ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveToMediaStore(download) else saveToAppDir(download)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToMediaStore(download: EngineDownload): Uri {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, download.fileName)
            put(MediaStore.Downloads.MIME_TYPE, DownloadNames.baseType(download.mimeType))
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("MediaStore recusou ${download.fileName}")
        runCatching {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Sem saída para $uri")
            out.use { download.body.copyTo(it) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        }.onFailure {
            // Arquivo pela metade não fica em Downloads.
            resolver.delete(uri, null, null)
        }.getOrThrow()
        return uri
    }

    private fun saveToAppDir(download: EngineDownload): Uri {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(context.filesDir, "downloads")
        dir.mkdirs()
        val target = uniqueFile(dir, download.fileName)
        target.outputStream().use { download.body.copyTo(it) }
        return Uri.fromFile(target)
    }

    private fun uniqueFile(dir: File, name: String): File {
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        var candidate = File(dir, name)
        var n = 1
        while (candidate.exists()) candidate = File(dir, "$base (${n++})$ext")
        return candidate
    }
}
