package io.github.gzimbra.searchmaster.engine

import java.io.InputStream

/**
 * Pedidos do motor que só o app sabe atender: janela nova, link para outro app, download e
 * seletor de arquivo. Instalado em [BrowserEngine.host] pela Activity; sem host o motor recusa.
 * Todas as chamadas chegam na main thread.
 */
interface EngineHost {
    /**
     * A página abriu janela nova (target=_blank, window.open). [session] já foi criada pelo motor
     * e ainda não carregou nada; o host a coloca nas abas. false = recusar.
     */
    fun onNewWindow(opener: EngineSession, session: EngineSession): Boolean

    /** A página pediu para fechar a própria janela (window.close() num popup de login, por exemplo). */
    fun onCloseRequest(session: EngineSession) = Unit

    /** URL que o motor não abre (intent:, mailto:, tel:, market:…). true = algum app tratou. */
    fun onExternalUri(uri: String): Boolean

    /** Resposta que o motor não exibe (Content-Disposition: attachment, tipo desconhecido). */
    fun onDownload(opener: EngineSession, download: EngineDownload)

    /** `<input type=file>`. URIs (content:// ou file://) escolhidas; null ou vazio = cancelado. */
    suspend fun pickFiles(mimeTypes: List<String>, multiple: Boolean): List<String>?

    /** Extensão quer instalar, atualizar ou ganhar permissão. Só o toque do usuário devolve true. */
    suspend fun confirmExtension(prompt: ExtensionPrompt): Boolean = false

    /** Janela de uma extensão: aba comum ou, com [popup], a janelinha do botão dela. false = recusar. */
    fun onExtensionWindow(session: EngineSession, popup: Boolean): Boolean = false

    /** Exportação do painel de segurança: grava [text] em Downloads. */
    suspend fun saveText(fileName: String, mimeType: String, text: String): Boolean = false
}

/** Corpo de um download. [body] deve ser lido fora da main thread e fechado por quem consome. */
class EngineDownload(
    val url: String,
    val mimeType: String,
    val fileName: String,
    val contentLength: Long,
    val body: InputStream
)
