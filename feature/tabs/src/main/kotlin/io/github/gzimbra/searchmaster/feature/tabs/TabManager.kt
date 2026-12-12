package io.github.gzimbra.searchmaster.feature.tabs

import io.github.gzimbra.searchmaster.engine.BrowserEngine
import io.github.gzimbra.searchmaster.engine.EngineSession
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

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

    fun open(url: String, private: Boolean = false, select: Boolean = true): Tab {
        val tab = Tab(engine.createSession(private))
        tab.session.loadUrl(url)
        _state.update { s ->
            s.copy(tabs = s.tabs + tab, selectedId = if (select || s.selectedId == null) tab.id else s.selectedId)
        }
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
        val remaining = current.tabs.filterNot { it.id == id }
        val nextSelected = when {
            current.selectedId != id -> current.selectedId
            remaining.isEmpty() -> null
            else -> remaining[minOf(index, remaining.lastIndex)].id
        }
        _state.value = TabsState(remaining, nextSelected)
    }

    /** Fecha todas as abas privadas; o contexto privado do motor é descartado com elas. */
    fun closePrivateTabs() {
        _state.value.tabs.filter { it.isPrivate }.forEach { close(it.id) }
    }
}
