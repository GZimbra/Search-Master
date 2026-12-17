package io.github.gzimbra.searchmaster

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.engine.DocumentFormats
import io.github.gzimbra.searchmaster.engine.DownloadNames
import io.github.gzimbra.searchmaster.engine.EngineDownload
import io.github.gzimbra.searchmaster.engine.EngineHost
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import java.io.File
import java.net.URISyntaxException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Atende o motor em nome da Activity: janelas novas viram abas, downloads vão para Downloads
 * (PDF e HTML abrem direto numa aba; Word, PowerPoint, ODT e Markdown no visualizador local),
 * links de app abrem o app, `<input type=file>` usa o
 * seletor do sistema. Criar em onCreate (registra launchers de resultado).
 */
class AppEngineHost(
    private val activity: ComponentActivity,
    private val tabs: TabManager,
    private val scope: CoroutineScope,
    private val downloads: DownloadCenter,
    private val viewer: DocumentViewer,
    /** Fecha abas/configurações por cima do navegador quando uma aba nova precisa aparecer. */
    private val onShowBrowser: () -> Unit
) : EngineHost {
    private var pending: CompletableDeferred<List<Uri>>? = null

    private val pickOne = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        pending?.complete(listOfNotNull(it))
    }
    private val pickMany = activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        pending?.complete(it)
    }

    override fun onNewWindow(opener: EngineSession, session: EngineSession): Boolean {
        tabs.adopt(session, opener)
        onShowBrowser()
        return true
    }

    override fun onCloseRequest(session: EngineSession) {
        if (tabs.state.value.tabs.any { it.id == session.id }) tabs.close(session.id)
    }

    override fun onExternalUri(uri: String): Boolean {
        val intent = parseExternal(uri) ?: return false
        return try {
            activity.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            // intent://…#Intent;S.browser_fallback_url=…;end: sem o app, abre a versão web.
            val fallback = intent.getStringExtra(FALLBACK_EXTRA)?.takeIf { it.startsWith("https://") }
            if (fallback != null) {
                tabs.state.value.selected?.session?.loadUrl(fallback)
            } else {
                toast("Nenhum app instalado abre este link")
            }
            false
        } catch (e: SecurityException) {
            // Activity não exportada ou protegida por permissão: a página não derruba o navegador.
            toast("Não foi possível abrir este link: ${e.javaClass.simpleName}")
            false
        } catch (e: IllegalArgumentException) {
            toast("Não foi possível abrir este link: ${e.javaClass.simpleName}")
            false
        }
    }

    override fun onDownload(opener: EngineSession, download: EngineDownload) {
        toast("Baixando ${download.fileName}… Acompanhe em Menu → Downloads")
        val result = downloads.start(download)
        // O download continua no escopo do app; a Activity só reage ao fim se ainda existir.
        scope.launch {
            val saved = result.await()
            closeIfBlank(opener, download.url)
            if (saved == null) {
                toast("Download de ${download.fileName} não concluído. Veja em Menu → Downloads")
                return@launch
            }
            if (opensInApp(download.mimeType, saved.fileName)) {
                openSaved(saved.uri, saved.fileName, download.mimeType, opener.isPrivate)
            } else {
                toast("${saved.fileName} salvo em Downloads")
            }
        }
    }

    /**
     * Abre um arquivo baixado: PDF, HTML e documentos numa aba do navegador; o resto no app do
     * sistema que abre aquele tipo (APK, ZIP, imagem, vídeo…).
     */
    fun openSaved(uri: Uri, fileName: String, mimeType: String, isPrivate: Boolean = false) {
        val type = DownloadNames.baseType(mimeType)
        when {
            DocumentFormats.isDocument(type, fileName) -> scope.launch { openDocument(uri, fileName, isPrivate) }
            opensInApp(type, fileName) -> {
                // pdf.js do Gecko (PDF) ou o próprio motor (HTML/texto) exibem o arquivo salvo.
                tabs.open(uri.toString(), private = isPrivate)
                onShowBrowser()
            }
            else -> openExternally(uri, type)
        }
    }

    private fun opensInApp(mimeType: String, fileName: String): Boolean {
        val type = DownloadNames.baseType(mimeType)
        return DocumentFormats.isDocument(type, fileName) ||
            DownloadNames.isPdf(type, fileName) ||
            type in IN_APP_TYPES
    }

    private fun openExternally(uri: Uri, mimeType: String) {
        // file:// (Android 8–9) não pode sair do app: vira content:// pelo FileProvider.
        val shared = if (uri.scheme == "file") {
            val path = uri.path ?: return toast("Arquivo não encontrado")
            runCatching {
                FileProvider.getUriForFile(activity, "${activity.packageName}.docviewer", File(path))
            }.getOrElse { return toast("Arquivo não encontrado") }
        } else {
            uri
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(shared, mimeType.ifBlank { "*/*" })
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            activity.startActivity(Intent.createChooser(intent, "Abrir com"))
        } catch (_: ActivityNotFoundException) {
            toast("Nenhum app instalado abre este arquivo")
        }
    }

    private suspend fun openDocument(saved: Uri, fileName: String, isPrivate: Boolean) {
        val url = runCatching { withContext(Dispatchers.IO) { viewer.render(saved, fileName) } }.getOrElse { e ->
            toast("$fileName está em Downloads, mas não foi possível exibir: ${e.message.orEmpty()}")
            return
        }
        tabs.open(url, private = isPrivate)
        onShowBrowser()
    }

    override suspend fun pickFiles(mimeTypes: List<String>, multiple: Boolean): List<String>? {
        pending?.cancel()
        val deferred = CompletableDeferred<List<Uri>>().also { pending = it }
        val types = mimeTypes.ifEmpty { listOf("*/*") }.toTypedArray()
        try {
            if (multiple) pickMany.launch(types) else pickOne.launch(types)
        } catch (_: ActivityNotFoundException) {
            return null
        }
        return try {
            deferred.await().map(Uri::toString)
        } finally {
            if (pending === deferred) pending = null
        }
    }

    /** Link com target=_blank que só baixa deixa aba vazia para trás. Fecha depois do download, não antes. */
    private fun closeIfBlank(opener: EngineSession, downloadUrl: String) {
        val state = opener.state.value
        val blank = UrlDisplay.isHome(state.url) || state.url == downloadUrl
        if (blank && !state.canGoBack && tabs.state.value.tabs.size > 1) tabs.close(opener.id)
    }

    private fun parseExternal(uri: String): Intent? = try {
        if (uri.startsWith("intent:", ignoreCase = true)) {
            Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                // Página não escolhe componente interno nem seletor: só apps que aceitam link do navegador.
                addCategory(Intent.CATEGORY_BROWSABLE)
                component = null
                selector = null
            }
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    } catch (_: URISyntaxException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_LONG).show()

    private companion object {
        const val FALLBACK_EXTRA = "browser_fallback_url"
        val IN_APP_TYPES = setOf("text/html", "application/xhtml+xml", "text/plain", "image/svg+xml")
    }
}
