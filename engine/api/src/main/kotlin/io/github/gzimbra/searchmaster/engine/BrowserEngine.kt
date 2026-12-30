package io.github.gzimbra.searchmaster.engine

/**
 * Fronteira única com o motor de renderização. Módulos feature:* só enxergam esta interface;
 * a implementação (GeckoView) vive em engine:gecko e é injetada pelo app.
 */
interface BrowserEngine {
    /** Cria uma sessão nova. [private] = nada persiste em disco (Fase 2). */
    fun createSession(private: Boolean = false): EngineSession

    /** Renderizador Compose da sessão. */
    val viewRenderer: EngineViewRenderer

    /** Quem atende janelas novas, downloads, links externos e seletor de arquivo. */
    var host: EngineHost?

    /** Endereço do painel de segurança já apontado para [pageUrl]. Null se o painel não carregou. */
    suspend fun securityPanelUrl(pageUrl: String): String? = null
}
