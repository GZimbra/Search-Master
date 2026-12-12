package io.github.gzimbra.searchmaster.engine

/** Contrato do bloqueador de conteúdo (uBlock Origin built-in na Fase 3). */
interface ContentBlocker {
    suspend fun install()

    suspend fun setEnabledForHost(host: String, enabled: Boolean)
}
