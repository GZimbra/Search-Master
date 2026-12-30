package io.github.gzimbra.searchmaster

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.engine.DocumentFormats
import io.github.gzimbra.searchmaster.engine.DownloadNames
import io.github.gzimbra.searchmaster.engine.EngineDownload
import io.github.gzimbra.searchmaster.engine.EngineHost
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.ExtensionPrompt
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import java.io.ByteArrayInputStream
import java.net.URISyntaxException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Atende o motor em nome da Activity: janelas novas viram abas, downloads vão para Downloads
 * (PDF e HTML abrem direto numa aba; Word, PowerPoint, ODT e Markdown no visualizador local),
 * links de app abrem o app, `<input type=file>` usa o
 * seletor do sistema. Criar em onCreate (registra launchers de resultado).
 */
// Um método por pedido do motor (EngineHost).
@Suppress("TooManyFunctions")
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
        if (session.id == _extensionPopup.value?.id) closeExtensionPopup()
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

            else -> openExternally(activity, uri, type)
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

    /** Pergunta sobre extensão à espera do toque; a tela mostra o diálogo (ExtensionDialogs). */
    private val _extensionPrompt = MutableStateFlow<PendingPrompt?>(null)
    val extensionPrompt: StateFlow<PendingPrompt?> = _extensionPrompt.asStateFlow()

    /** Janela do botão de uma extensão, por cima do navegador. */
    private val _extensionPopup = MutableStateFlow<EngineSession?>(null)
    val extensionPopup: StateFlow<EngineSession?> = _extensionPopup.asStateFlow()

    override suspend fun confirmExtension(prompt: ExtensionPrompt): Boolean {
        // Um pedido por vez: outro que chegue no meio é recusado, não empilhado sobre o primeiro.
        if (_extensionPrompt.value != null) return false
        val pending = PendingPrompt(prompt)
        _extensionPrompt.value = pending
        return try {
            pending.answer.await()
        } finally {
            _extensionPrompt.value = null
        }
    }

    override fun onExtensionWindow(session: EngineSession, popup: Boolean): Boolean {
        if (popup) {
            closeExtensionPopup()
            _extensionPopup.value = session
        } else {
            closeExtensionPopup()
            tabs.adopt(session, tabs.state.value.selected?.session)
            onShowBrowser()
        }
        return true
    }

    fun closeExtensionPopup() {
        _extensionPopup.value?.close()
        _extensionPopup.value = null
    }

    override suspend fun saveText(fileName: String, mimeType: String, text: String): Boolean {
        val bytes = text.toByteArray()
        val download = EngineDownload("", mimeType, fileName, bytes.size.toLong(), ByteArrayInputStream(bytes))
        return downloads.start(download).await() != null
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
    }
}
