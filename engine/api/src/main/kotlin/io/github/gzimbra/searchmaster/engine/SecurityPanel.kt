package io.github.gzimbra.searchmaster.engine

/** O que o painel de segurança mostra e só o app conhece (banco, tema). Independe de Activity. */
interface PanelData {
    /** Cores do tema em #RRGGBB: "accent" e "background". */
    fun themeColors(): Map<String, String>

    suspend fun storedData(): List<StoredData>

    /** Apaga o item [id] de [storedData]. false = id desconhecido. */
    suspend fun clear(id: String): Boolean
}

/** Uma linha de "o que está registrado no aparelho". [warning] aparece antes de apagar. */
class StoredData(
    val id: String,
    val label: String,
    val text: String,
    val count: Int? = null,
    val clearable: Boolean = false,
    val warning: String = "",
    val detail: String = ""
)

/** Pedido de instalação, atualização ou permissão extra de uma extensão. */
class ExtensionPrompt(val kind: Kind, val name: String, val version: String, val permissions: List<String>) {
    enum class Kind { Install, Update, Optional }
}
