package io.github.gzimbra.searchmaster.engine

/** Permissões de extensão em linguagem comum, das mais sensíveis para as menos. */
object ExtensionPermissions {
    private const val ALL_SITES = "Ler e alterar dados em todos os sites, inclusive senhas digitadas"
    private const val MAX_HOSTS = 5

    private val texts = linkedMapOf(
        "nativeMessaging" to "Trocar mensagens com o aplicativo do navegador",
        "webRequestBlocking" to "Bloquear ou alterar o tráfego dos sites",
        "declarativeNetRequest" to "Bloquear conteúdo em qualquer página",
        "webRequest" to "Ver os endereços que as páginas acessam",
        "proxy" to "Desviar o tráfego do navegador por outro servidor",
        "cookies" to "Ler e alterar cookies, inclusive os de login",
        "history" to "Ler o histórico de navegação",
        "browsingData" to "Apagar dados de navegação",
        "tabs" to "Ver o endereço e o título das abas abertas",
        "webNavigation" to "Acompanhar cada página que você abre",
        "scripting" to "Inserir código nas páginas permitidas",
        "clipboardRead" to "Ler a área de transferência",
        "clipboardWrite" to "Escrever na área de transferência",
        "geolocation" to "Saber sua localização",
        "downloads" to "Baixar arquivos e ver os downloads",
        "management" to "Ver e controlar outras extensões",
        "privacy" to "Mudar configurações de privacidade",
        "bookmarks" to "Ler e alterar favoritos",
        "notifications" to "Mostrar notificações",
        "unlimitedStorage" to "Guardar dados sem limite de espaço"
    )

    /** Permissões inofensivas (storage, alarms, menus…) ficam de fora para não esconder as que importam. */
    fun describe(permissions: List<String>, origins: List<String>): List<String> {
        val all = (permissions.filter(::isHost) + origins).distinct()
        val hosts = all.mapNotNull(::hostOf).distinct()
        val out = mutableListOf<String>()
        if (all.any(::isEverySite)) {
            out += ALL_SITES
        } else if (hosts.isNotEmpty()) {
            val more = if (hosts.size > MAX_HOSTS) " e mais ${hosts.size - MAX_HOSTS}" else ""
            out += "Ler e alterar dados em ${hosts.take(MAX_HOSTS).joinToString(", ")}$more"
        }
        texts.forEach { (name, text) -> if (name in permissions) out += text }
        return out
    }

    private fun isHost(value: String) = "://" in value || value == "<all_urls>"

    private fun isEverySite(value: String) = value == "<all_urls>" || hostPart(value) == "*"

    private fun hostPart(pattern: String) = pattern.substringAfter("://", "").substringBefore('/')

    private fun hostOf(pattern: String): String? = hostPart(pattern).removePrefix("*.").ifEmpty { null }
}
