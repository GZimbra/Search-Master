package io.github.gzimbra.searchmaster.engine.gecko

import android.content.Context
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import io.github.gzimbra.searchmaster.engine.DownloadNames
import io.github.gzimbra.searchmaster.engine.EngineDownload
import io.github.gzimbra.searchmaster.engine.EngineHost
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.EngineSessionState
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebResponse

/**
 * Todas as chamadas devem vir da main thread (exigência do GeckoSession).
 *
 * [openNow] = false só para janelas pedidas pela página (onNewSession): o Gecko exige receber a
 * sessão fechada e a abre ele mesmo, já ligada à página que pediu.
 */
@Suppress("TooManyFunctions")
internal class GeckoEngineSession(
    private val runtime: GeckoRuntime,
    override val isPrivate: Boolean,
    private val context: Context,
    private val host: () -> EngineHost?,
    private val monitor: GeckoMonitor,
    openNow: Boolean = true,
    initialUrl: String = ""
) : EngineSession {
    override val id: String = UUID.randomUUID().toString()

    private val _state = MutableStateFlow(EngineSessionState(url = initialUrl))

    /** Seletor de arquivo espera o usuário; morre com a sessão. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    override val state: StateFlow<EngineSessionState> = _state.asStateFlow()

    private var firstPaint = CompletableDeferred<Unit>()

    // Delegates declarados antes de _geckoSession: inicializadores de propriedade rodam em ordem,
    // e newGeckoSession() lê estes campos. Na ordem inversa eles seriam null.
    private val progress = object : GeckoSession.ProgressDelegate {
        override fun onPageStart(session: GeckoSession, url: String) {
            _state.update { it.copy(url = url, isLoading = true, progress = 0) }
        }

        override fun onPageStop(session: GeckoSession, success: Boolean) {
            _state.update { it.copy(isLoading = false, progress = PROGRESS_DONE) }
        }

        override fun onProgressChange(session: GeckoSession, progress: Int) {
            _state.update { it.copy(progress = progress) }
        }

        override fun onSecurityChange(
            session: GeckoSession,
            securityInfo: GeckoSession.ProgressDelegate.SecurityInformation
        ) {
            _state.update { it.copy(isSecure = securityInfo.isSecure) }
        }
    }

    private val navigation = object : GeckoSession.NavigationDelegate {
        override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) {
            _state.update { it.copy(canGoBack = canGoBack) }
        }

        override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) {
            _state.update { it.copy(canGoForward = canGoForward) }
        }

        // pushState/âncora não disparam onPageStart: sem isto a barra fica com a URL velha (YouTube, SPAs).
        override fun onLocationChange(
            session: GeckoSession,
            url: String?,
            perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>,
            hasUserGesture: Boolean
        ) {
            if (url != null) _state.update { it.copy(url = url) }
        }

        override fun onLoadRequest(
            session: GeckoSession,
            request: GeckoSession.NavigationDelegate.LoadRequest
        ): GeckoResult<AllowOrDeny>? {
            val scheme = Uri.parse(request.uri).scheme?.lowercase()
            if (scheme == null || scheme in ENGINE_SCHEMES) return null
            // intent:, mailto:, tel:, market:, whatsapp:… vão para o app do sistema.
            host()?.onExternalUri(request.uri)
            return GeckoResult.deny()
        }

        override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession>? {
            val host = host()?.takeUnless { closed } ?: return null
            val hostProvider = this@GeckoEngineSession.host
            val child = GeckoEngineSession(runtime, isPrivate, context, hostProvider, monitor, false, uri)
            val accepted = runCatching { host.onNewWindow(this@GeckoEngineSession, child) }.getOrDefault(false)
            if (!accepted) child.close()
            // Popup de login (Google, Apple) fechado antes de o Gecko abrir a sessão: entrega null, não
            // uma sessão já fechada.
            return if (accepted && !child.closed) GeckoResult.fromValue(child.geckoSession.value) else null
        }
    }

    private val prompts = object : GeckoSession.PromptDelegate {
        override fun onFilePrompt(
            session: GeckoSession,
            prompt: GeckoSession.PromptDelegate.FilePrompt
        ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? {
            val host = host() ?: return null
            val result = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
            val types = prompt.mimeTypes.orEmpty().filter { '/' in it }
            val multiple = prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE
            scope.launch {
                val picked = runCatching { host.pickFiles(types, multiple) }.getOrNull().orEmpty()
                val uris = picked.map(Uri::parse).let { if (multiple) it else it.take(1) }
                val response = runCatching {
                    if (uris.isEmpty()) prompt.dismiss() else prompt.confirm(context, uris.toTypedArray())
                }.getOrElse { prompt.dismiss() }
                result.complete(response)
            }
            return result
        }
    }

    private val content = object : GeckoSession.ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            _state.update { it.copy(title = title.orEmpty()) }
        }

        override fun onFirstComposite(session: GeckoSession) {
            firstPaint.complete(Unit)
        }

        override fun onExternalResponse(session: GeckoSession, response: WebResponse) {
            val body = response.body ?: return
            val host = host()
            if (host == null) {
                body.close()
                return
            }
            val type = response.header("Content-Type") ?: "application/octet-stream"
            val name = DownloadNames.fileName(response.uri, type, response.header("Content-Disposition"))
            val length = response.header("Content-Length")?.toLongOrNull() ?: -1L
            host.onDownload(this@GeckoEngineSession, EngineDownload(response.uri, type, name, length, body))
        }

        // Popup de OAuth (Google, Apple, Microsoft) chama window.close() ao terminar.
        override fun onCloseRequest(session: GeckoSession) {
            if (!closed) host()?.onCloseRequest(this@GeckoEngineSession)
        }

        override fun onCrash(session: GeckoSession) = recover()

        override fun onKill(session: GeckoSession) = recover()
    }

    private val blocking = object : ContentBlocking.Delegate {
        override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) {
            monitor.onBlocked(_state.value.url, event)
        }
    }

    /** Troca quando o processo de conteúdo cai; o renderer observa e religa a GeckoView. */
    private val _geckoSession = MutableStateFlow(newGeckoSession(openNow))
    val geckoSession: StateFlow<GeckoSession> = _geckoSession.asStateFlow()

    internal var closed = false
        private set

    /**
     * View que desenha esta sessão agora (o renderer mantém). Ligar numa view nova rearma o aviso
     * de primeiro quadro. A captura de miniatura precisa dela.
     */
    internal var view: GeckoView? = null
        set(value) {
            if (value != null && value !== field && firstPaint.isCompleted) firstPaint = CompletableDeferred()
            field = value
        }

    /** Janela do botão de uma extensão: não é aba, então nunca vira a aba ativa. */
    internal var isPopup = false

    internal fun onShown() {
        if (!isPopup) monitor.onShown(this)
    }

    override fun loadUrl(url: String) {
        _geckoSession.value.loadUri(url)
    }

    override fun goBack() = _geckoSession.value.goBack()

    override fun goForward() = _geckoSession.value.goForward()

    override fun reload() = _geckoSession.value.reload()

    override fun stop() = _geckoSession.value.stop()

    override fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        _geckoSession.value.close()
    }

    override suspend fun awaitFirstPaint() = firstPaint.await()

    override suspend fun captureThumbnail(maxWidth: Int): ImageBitmap? =
        view?.takeIf { !closed && it.session === _geckoSession.value }?.captureThumbnail(maxWidth)

    private fun newGeckoSession(open: Boolean = true): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(isPrivate)
            // Sem isto o Gecko ignora o nível de bloqueio definido em GeckoProtections.
            .useTrackingProtection(true)
            .build()
        return GeckoSession(settings).apply {
            progressDelegate = progress
            navigationDelegate = navigation
            contentDelegate = content
            promptDelegate = prompts
            contentBlockingDelegate = blocking
            if (open) open(runtime)
        }
    }

    private fun recover() {
        if (closed) return
        val lastUrl = _state.value.url
        _geckoSession.value.close()
        _state.update { it.copy(isLoading = false, progress = 0, crashCount = it.crashCount + 1) }
        _geckoSession.value = newGeckoSession()
        if (lastUrl.isNotEmpty()) loadUrl(lastUrl)
    }

    private companion object {
        const val PROGRESS_DONE = 100

        /** Esquemas que o próprio Gecko carrega; o resto vai para outro app. */
        val ENGINE_SCHEMES = setOf(
            "http", "https", "about", "data", "blob", "javascript", "file", "content",
            "resource", "moz-extension", "view-source"
        )
    }
}

/** Cabeçalho sem diferenciar maiúsculas (o mapa do Gecko não garante a grafia). */
private fun WebResponse.header(name: String): String? =
    headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
