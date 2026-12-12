package io.github.gzimbra.searchmaster.engine

import kotlinx.coroutines.flow.StateFlow

interface EngineSession : AutoCloseable {
    val id: String
    val isPrivate: Boolean
    val state: StateFlow<EngineSessionState>

    fun loadUrl(url: String)

    fun goBack()

    fun goForward()

    fun reload()

    fun stop()
}

data class EngineSessionState(
    val url: String = "",
    val title: String = "",
    /** 0..100 */
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isSecure: Boolean = false,
    /** Processo de conteúdo caiu ou foi morto; a sessão foi recriada. */
    val crashCount: Int = 0
)
