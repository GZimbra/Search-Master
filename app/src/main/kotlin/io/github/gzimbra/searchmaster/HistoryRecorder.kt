package io.github.gzimbra.searchmaster

import io.github.gzimbra.searchmaster.data.HistoryRepository
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Grava no histórico cada página http(s) que termina de carregar em aba normal.
 * Abas privadas nunca são observadas. Um coletor por sessão, criado/cancelado conforme as abas.
 */
class HistoryRecorder(
    private val tabs: TabManager,
    private val history: HistoryRepository,
    private val scope: CoroutineScope
) {
    private val jobs = mutableMapOf<String, Job>()

    fun start() {
        scope.launch {
            tabs.state.collect { state ->
                val sessions = state.tabs.filterNot { it.isPrivate }.associate { it.id to it.session }
                (jobs.keys - sessions.keys).forEach { jobs.remove(it)?.cancel() }
                (sessions.keys - jobs.keys).forEach { id -> jobs[id] = observe(sessions.getValue(id)) }
            }
        }
    }

    private fun observe(session: EngineSession) = scope.launch {
        session.state
            .filter { !it.isLoading && (it.url.startsWith("https://") || it.url.startsWith("http://")) }
            .distinctUntilChangedBy { it.url }
            .collect { runCatching { history.record(it.url, it.title) } }
    }
}
