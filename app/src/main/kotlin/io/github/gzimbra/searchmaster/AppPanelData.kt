package io.github.gzimbra.searchmaster

import io.github.gzimbra.searchmaster.data.BookmarkRepository
import io.github.gzimbra.searchmaster.data.DownloadRepository
import io.github.gzimbra.searchmaster.data.HistoryRepository
import io.github.gzimbra.searchmaster.data.LoginRepository
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.engine.PanelData
import io.github.gzimbra.searchmaster.engine.StoredData
import kotlinx.coroutines.flow.first

/** O que o app guarda no banco, em linguagem comum, para o painel de segurança. */
class AppPanelData(
    private val bookmarks: BookmarkRepository,
    private val history: HistoryRepository,
    private val logins: LoginRepository,
    private val downloads: DownloadRepository
) : PanelData {
    override fun themeColors(): Map<String, String> = mapOf(
        "accent" to hex(NeonPalette.spec.accent),
        "background" to hex(NeonPalette.spec.background)
    )

    override suspend fun storedData(): List<StoredData> = listOf(
        StoredData(
            id = HISTORY,
            label = "Histórico",
            text = "Páginas que você abriu fora do modo privado, com data e hora.",
            count = history.count.first(),
            clearable = true,
            warning = "As sugestões baseadas em visitas também somem."
        ),
        StoredData(
            id = "bookmarks",
            label = "Favoritos",
            text = "Endereços que você salvou. Apague um por um em Favoritos e histórico.",
            count = bookmarks.count.first()
        ),
        StoredData(
            id = LOGINS,
            label = "Senhas salvas",
            text = "Importadas por você. Cifradas com AES-256 e uma chave presa ao aparelho.",
            count = logins.count.first(),
            clearable = true,
            warning = "Todas as senhas salvas no navegador são apagadas. Não dá para desfazer."
        ),
        StoredData(
            id = DOWNLOADS,
            label = "Lista de downloads",
            text = "Nome, origem e data de cada arquivo. Apagar a lista não apaga os arquivos.",
            count = downloads.items.first().size,
            clearable = true
        )
    )

    override suspend fun clear(id: String): Boolean {
        when (id) {
            HISTORY -> history.clear()
            LOGINS -> logins.clear()
            DOWNLOADS -> downloads.clearFinished()
            else -> return false
        }
        return true
    }

    private fun hex(argb: Int) = "#%06X".format(argb and RGB)

    private companion object {
        const val HISTORY = "history"
        const val LOGINS = "logins"
        const val DOWNLOADS = "downloads"
        const val RGB = 0xFFFFFF
    }
}
