package io.github.gzimbra.searchmaster.engine.gecko

import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.EngineSessionState
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings

/** Todas as chamadas devem vir da main thread (exigência do GeckoSession). */
internal class GeckoEngineSession(private val runtime: GeckoRuntime, override val isPrivate: Boolean) : EngineSession {
    override val id: String = UUID.randomUUID().toString()

    private val _state = MutableStateFlow(EngineSessionState())
    override val state: StateFlow<EngineSessionState> = _state.asStateFlow()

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
    }

    private val content = object : GeckoSession.ContentDelegate {
        override fun onTitleChange(session: GeckoSession, title: String?) {
            _state.update { it.copy(title = title.orEmpty()) }
        }

        override fun onCrash(session: GeckoSession) = recover()

        override fun onKill(session: GeckoSession) = recover()
    }

    /** Troca quando o processo de conteúdo cai; o renderer observa e religa a GeckoView. */
    private val _geckoSession = MutableStateFlow(newGeckoSession())
    val geckoSession: StateFlow<GeckoSession> = _geckoSession.asStateFlow()

    private var closed = false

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
        _geckoSession.value.close()
    }

    private fun newGeckoSession(): GeckoSession {
        val settings = GeckoSessionSettings.Builder()
            .usePrivateMode(isPrivate)
            .build()
        return GeckoSession(settings).apply {
            progressDelegate = progress
            navigationDelegate = navigation
            contentDelegate = content
            open(runtime)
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
    }
}
