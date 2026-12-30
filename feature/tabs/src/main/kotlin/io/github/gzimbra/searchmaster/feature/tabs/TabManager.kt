package io.github.gzimbra.searchmaster.feature.tabs

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.gzimbra.searchmaster.engine.BrowserEngine
import io.github.gzimbra.searchmaster.engine.EngineSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

data class Tab(val session: EngineSession) {
    val id: String get() = session.id
    val isPrivate: Boolean get() = session.isPrivate
}

data class TabsState(val tabs: List<Tab> = emptyList(), val selectedId: String? = null) {
    val selected: Tab? get() = tabs.firstOrNull { it.id == selectedId }
}

/**
 * Gerenciador de abas em memória. Persistência via SessionState e suspensão entram na Fase 2/4.
 * Não thread-safe: chamar da main thread, como o próprio motor exige.
 */
class TabManager(private val engine: BrowserEngine) {
    private val _state = MutableStateFlow(TabsState())
    val state: StateFlow<TabsState> = _state.asStateFlow()

    /** Última miniatura de cada aba, só em memória (aba privada nunca vai para disco). */
    private val _thumbnails = MutableStateFlow<Map<String, ImageBitmap>>(emptyMap())
    val thumbnails: StateFlow<Map<String, ImageBitmap>> = _thumbnails.asStateFlow()

    private var fullShot: Pair<String, ImageBitmap>? = null

    /** Aba que abriu cada aba adotada: ao fechar a filha selecionada, a seleção volta para ela. */
    private val openers = mutableMapOf<String, String>()

    /**
     * Fotografa a aba selecionada (a única que está na tela) com [capture], em resolução cheia, e
     * guarda a miniatura. Sem efeito se ela não estiver desenhada ou tiver sido fechada durante a
     * captura.
     */
    suspend fun captureSelected(capture: suspend () -> ImageBitmap?): ImageBitmap? {
        val id = _state.value.selectedId ?: return null
        val image = capture()?.takeIf { isOpen(id) }
        if (image != null) {
            fullShot = id to image
            // A foto cheia já serve ao card; a reduzida a substitui para liberar memória.
            _thumbnails.update { it + (id to image) }
            val small = withContext(Dispatchers.Default) { image.shrink(THUMBNAIL_WIDTH_PX) }
            if (isOpen(id)) _thumbnails.update { it + (id to small) }
        }
        return image
    }

    /** Melhor imagem da aba: a foto cheia, se for a da vez, ou a miniatura. */
    internal fun imageOf(id: String): ImageBitmap? =
        fullShot?.takeIf { it.first == id }?.second ?: _thumbnails.value[id]

    /** A foto cheia pesa alguns MB: só vive durante a transição e com a grade aberta. */
    fun releaseFullShot() {
        fullShot = null
    }

    private fun isOpen(id: String) = _state.value.tabs.any { it.id == id }

    fun open(url: String, private: Boolean = false, select: Boolean = true): Tab {
        val tab = Tab(engine.createSession(private))
        tab.session.loadUrl(url)
        _state.update { s ->
            s.copy(tabs = s.tabs + tab, selectedId = if (select || s.selectedId == null) tab.id else s.selectedId)
        }
        return tab
    }

    /**
     * Coloca nas abas uma sessão que o motor já criou (target=_blank, window.open), logo depois
     * da aba que a abriu. Não carrega nada: o próprio motor navega. Fechar a aba volta para quem abriu.
     */
    fun adopt(session: EngineSession, opener: EngineSession? = null, select: Boolean = true): Tab {
        val tab = Tab(session)
        _state.update { s ->
            val at = s.tabs.indexOfFirst { it.id == opener?.id }.let { if (it < 0) s.tabs.size else it + 1 }
            val tabs = s.tabs.toMutableList().apply { add(at, tab) }
            s.copy(tabs = tabs, selectedId = if (select || s.selectedId == null) tab.id else s.selectedId)
        }
        if (opener != null) openers[tab.id] = opener.id
        return tab
    }

    fun select(id: String) {
        _state.update { s -> if (s.tabs.any { it.id == id }) s.copy(selectedId = id) else s }
    }

    fun close(id: String) {
        val current = _state.value
        val index = current.tabs.indexOfFirst { it.id == id }
        if (index < 0) return
        current.tabs[index].session.close()
        _thumbnails.update { it - id }
        val remaining = current.tabs.filterNot { it.id == id }
        val opener = openers.remove(id)?.takeIf { o -> remaining.any { it.id == o } }
        openers.values.removeAll { it == id }
        val nextSelected = when {
            current.selectedId != id -> current.selectedId
            remaining.isEmpty() -> null
            opener != null -> opener
            else -> remaining[minOf(index, remaining.lastIndex)].id
        }
        _state.value = TabsState(remaining, nextSelected)
    }

    /** Fecha todas as abas privadas; o contexto privado do motor é descartado com elas. */
    fun closePrivateTabs() {
        _state.value.tabs.filter { it.isPrivate }.forEach { close(it.id) }
    }

    private companion object {
        /** Card tem ~170 dp; a folga é para o card crescer até a tela cheia (≈1,2 MB por aba em RGB_565). */
        const val THUMBNAIL_WIDTH_PX = 540
    }
}

private fun ImageBitmap.shrink(maxWidth: Int): ImageBitmap {
    if (width <= maxWidth) return this
    val source = asAndroidBitmap()
    val scaled = Bitmap.createScaledBitmap(source, maxWidth, (height * maxWidth / width).coerceAtLeast(1), true)
    // RGB_565: metade da memória, sem alpha (página é opaca).
    val compact = scaled.copy(Bitmap.Config.RGB_565, false) ?: scaled
    if (compact !== scaled) scaled.recycle()
    return compact.asImageBitmap()
}
