package io.github.gzimbra.searchmaster.importer

/** Favorito lido de um export do Chrome. [folders] = caminho da raiz até a pasta, sem a raiz. */
data class ImportedBookmark(val title: String, val url: String, val folders: List<String>, val addedAtMillis: Long?)

/** Visita do histórico (Google Takeout, `BrowserHistory.json`). */
data class ImportedVisit(val url: String, val title: String, val visitedAtMillis: Long)

/** Linha do CSV do Gerenciador de Senhas do Google. [origin] = esquema + host (+ porta). */
data class ImportedLogin(val origin: String, val username: String, val password: String, val note: String?)

/** Resultado bruto de um arquivo; [skipped] conta entradas descartadas (esquema inválido, linha quebrada). */
data class ImportBatch(
    val bookmarks: List<ImportedBookmark> = emptyList(),
    val visits: List<ImportedVisit> = emptyList(),
    val logins: List<ImportedLogin> = emptyList(),
    val skipped: Int = 0
) {
    operator fun plus(other: ImportBatch) = ImportBatch(
        bookmarks + other.bookmarks,
        visits + other.visits,
        logins + other.logins,
        skipped + other.skipped
    )

    val isEmpty: Boolean get() = bookmarks.isEmpty() && visits.isEmpty() && logins.isEmpty()
}

open class ImportException(message: String, cause: Throwable? = null) : Exception(message, cause)

class ImportTooLargeException(message: String) : ImportException(message)
