package io.github.gzimbra.searchmaster.engine

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

interface EngineSession : AutoCloseable {
    val id: String
    val isPrivate: Boolean
    val state: StateFlow<EngineSessionState>

    fun loadUrl(url: String)

    fun goBack()

    fun goForward()

    fun reload()

    fun stop()

    /**
     * Miniatura do conteúdo visível, com no máximo [maxWidth] px de largura. Só funciona com a
     * sessão desenhada na tela; fora dela devolve null. Chamar da main thread.
     */
    suspend fun captureThumbnail(maxWidth: Int): ImageBitmap? = null

    /**
     * Suspende até o primeiro quadro composto depois que a sessão foi ligada à view. Retorna na
     * hora se ela já está pintada. Use com timeout: o motor pode não avisar.
     */
    suspend fun awaitFirstPaint() = Unit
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

/**
 * Estado sem o progresso de carregamento. O progresso muda dezenas de vezes por página; quem só
 * mostra URL, título e botões observa isto e não recompõe a cada passo. Valor inicial: [chromeSnapshot].
 */
fun EngineSession.chromeState(): Flow<EngineSessionState> = state.map { it.withoutProgress() }.distinctUntilChanged()

fun EngineSession.chromeSnapshot(): EngineSessionState = state.value.withoutProgress()

private fun EngineSessionState.withoutProgress() = if (progress == 0) this else copy(progress = 0)
