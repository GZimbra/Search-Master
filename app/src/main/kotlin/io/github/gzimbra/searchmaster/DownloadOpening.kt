package io.github.gzimbra.searchmaster

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import io.github.gzimbra.searchmaster.engine.DocumentFormats
import io.github.gzimbra.searchmaster.engine.DownloadNames
import java.io.File

/** Tipos que o próprio motor exibe numa aba. */
private val IN_APP_TYPES = setOf("text/html", "application/xhtml+xml", "text/plain", "image/svg+xml")

/** PDF, HTML, texto e documentos abrem numa aba do navegador. */
internal fun opensInApp(mimeType: String, fileName: String): Boolean {
    val type = DownloadNames.baseType(mimeType)
    return DocumentFormats.isDocument(type, fileName) ||
        DownloadNames.isPdf(type, fileName) ||
        type in IN_APP_TYPES
}

/** Arquivo sem visualizador interno: escolhe o app do sistema (APK, ZIP, imagem, vídeo…). */
internal fun openExternally(activity: Activity, uri: Uri, mimeType: String) {
    // file:// (Android 8–9) não pode sair do app: vira content:// pelo FileProvider.
    val shared = if (uri.scheme == "file") {
        val path = uri.path ?: return toast(activity, "Arquivo não encontrado")
        runCatching {
            FileProvider.getUriForFile(activity, "${activity.packageName}.docviewer", File(path))
        }.getOrElse { return toast(activity, "Arquivo não encontrado") }
    } else {
        uri
    }
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(shared, mimeType.ifBlank { "*/*" })
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        activity.startActivity(Intent.createChooser(intent, "Abrir com"))
    } catch (_: ActivityNotFoundException) {
        toast(activity, "Nenhum app instalado abre este arquivo")
    }
}

private fun toast(activity: Activity, text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()
