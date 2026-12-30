package io.github.gzimbra.searchmaster.engine.gecko

import io.github.gzimbra.searchmaster.engine.EngineHost
import io.github.gzimbra.searchmaster.engine.ExtensionPermissions
import io.github.gzimbra.searchmaster.engine.ExtensionPrompt
import kotlinx.coroutines.CoroutineScope
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/**
 * Extensões do catálogo da Mozilla. O Gecko confere a assinatura do pacote; aqui ficam o pedido de
 * confirmação ao usuário, a lista, as ações e as janelas que elas abrem. Main thread.
 */
@Suppress("TooManyFunctions")
internal class GeckoExtensions(
    private val runtime: GeckoRuntime,
    private val scope: CoroutineScope,
    private val host: () -> EngineHost?,
    /** Sessão nova para a extensão. O argumento diz se já deve ser aberta. */
    private val newSession: (open: Boolean) -> GeckoEngineSession
) {
    private val controller get() = runtime.webExtensionController
    private val actions = mutableMapOf<String, WebExtension.Action>()
    private var known: List<WebExtension> = emptyList()

    private val prompts = object : WebExtensionController.PromptDelegate {
        override fun onInstallPromptRequest(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
            dataCollectionPermissions: Array<String>
        ): GeckoResult<WebExtension.PermissionPromptResponse> {
            val refused = WebExtension.PermissionPromptResponse(false, false, false)
            return scope.geckoResult(refused) {
                val ok = confirm(ExtensionPrompt.Kind.Install, extension, permissions, origins)
                // Modo privado e coleta de dados ficam desligados: o usuário liga depois, se quiser.
                WebExtension.PermissionPromptResponse(ok, false, false)
            }
        }

        override fun onUpdatePrompt(
            extension: WebExtension,
            newPermissions: Array<String>,
            newOrigins: Array<String>,
            newDataCollectionPermissions: Array<String>
        ) = allowIf(ExtensionPrompt.Kind.Update, extension, newPermissions, newOrigins)

        override fun onOptionalPrompt(
            extension: WebExtension,
            permissions: Array<String>,
            origins: Array<String>,
            dataCollectionPermissions: Array<String>
        ) = allowIf(ExtensionPrompt.Kind.Optional, extension, permissions, origins)
    }

    private val tabs = object : WebExtension.TabDelegate {
        override fun onNewTab(
            source: WebExtension,
            createDetails: WebExtension.CreateTabDetails
        ): GeckoResult<GeckoSession>? = window(open = false, popup = false)

        override fun onOpenOptionsPage(source: WebExtension) = openOptions(source)
    }

    private val buttons = object : WebExtension.ActionDelegate {
        override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            // session != null é só um ajuste (ícone, contador) daquela aba; o clique usa a ação padrão.
            if (session == null) actions[extension.id] = action
        }

        override fun onPageAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
            if (session == null && extension.id !in actions) actions[extension.id] = action
        }

        override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) =
            window(open = true, popup = true)

        override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action) =
            window(open = true, popup = true)
    }

    suspend fun start() {
        controller.promptDelegate = prompts
        refresh()
    }

    private suspend fun refresh(): List<WebExtension> {
        known = controller.list().await().orEmpty()
        known.filterNot { it.isBuiltIn }.forEach(::attach)
        return known
    }

    private fun attach(extension: WebExtension) {
        extension.setActionDelegate(buttons)
        extension.tabDelegate = tabs
    }

    suspend fun toJson(): JSONArray = JSONArray().apply { refresh().forEach { put(describe(it)) } }

    private fun describe(extension: WebExtension): JSONObject {
        val meta = extension.metaData
        val permissions = ExtensionPermissions.describe(
            meta.requiredPermissions.toList() + meta.grantedOptionalPermissions,
            meta.requiredOrigins.toList() + meta.grantedOptionalOrigins
        )
        return JSONObject()
            .put("id", extension.id)
            .put("name", meta.name ?: extension.id)
            .put("version", meta.version)
            .put("description", meta.description.orEmpty())
            .put("creator", meta.creatorName.orEmpty())
            .put("enabled", meta.enabled)
            .put("builtin", extension.isBuiltIn)
            .put("private", meta.allowedInPrivateBrowsing)
            .put("canPrivate", meta.incognito != "not_allowed")
            .put("canUpdate", true)
            .put("popup", extension.id in actions)
            .put("options", !meta.optionsPageUrl.isNullOrEmpty())
            .put("permissions", JSONArray(permissions))
    }

    suspend fun install(url: String) {
        require(url.startsWith(STORE)) { "Só é possível instalar pelo catálogo da Mozilla." }
        try {
            controller.install(url, WebExtensionController.INSTALLATION_METHOD_MANAGER).await()?.let(::attach)
        } catch (e: WebExtension.InstallException) {
            throw IllegalStateException(installError(e.code), e)
        }
    }

    suspend fun run(id: String, action: String) {
        val extension = refresh().firstOrNull { it.id == id && !it.isBuiltIn }
        requireNotNull(extension) { "Extensão não encontrada." }
        when (action) {
            "enable" -> controller.enable(extension, WebExtensionController.EnableSource.USER).await()

            "disable" -> controller.disable(extension, WebExtensionController.EnableSource.USER).await()

            "private-on" -> controller.setAllowedInPrivateBrowsing(extension, true).await()

            "private-off" -> controller.setAllowedInPrivateBrowsing(extension, false).await()

            "update" -> controller.update(extension).await()

            "options" -> openOptions(extension)

            "open" -> requireNotNull(actions[id]) { "Esta extensão não tem janela." }.click()

            "remove" -> {
                controller.uninstall(extension).await()
                actions.remove(id)
            }

            else -> throw IllegalArgumentException("Ação desconhecida.")
        }
    }

    private fun openOptions(extension: WebExtension) {
        val url = extension.metaData.optionsPageUrl?.takeIf { it.isNotEmpty() } ?: return
        val session = newSession(true)
        session.loadUrl(url)
        if (host()?.onExtensionWindow(session, popup = false) != true) session.close()
    }

    private fun window(open: Boolean, popup: Boolean): GeckoResult<GeckoSession>? {
        val host = host() ?: return null
        val session = newSession(open).apply { isPopup = popup }
        val accepted = host.onExtensionWindow(session, popup)
        if (!accepted) session.close()
        return if (accepted) GeckoResult.fromValue(session.geckoSession.value) else null
    }

    private suspend fun confirm(
        kind: ExtensionPrompt.Kind,
        extension: WebExtension,
        permissions: Array<String>,
        origins: Array<String>
    ): Boolean {
        val texts = ExtensionPermissions.describe(permissions.toList(), origins.toList())
        val meta = extension.metaData
        return host()?.confirmExtension(ExtensionPrompt(kind, meta.name ?: extension.id, meta.version, texts)) == true
    }

    private fun allowIf(
        kind: ExtensionPrompt.Kind,
        extension: WebExtension,
        permissions: Array<String>,
        origins: Array<String>
    ): GeckoResult<AllowOrDeny> = scope.geckoResult(AllowOrDeny.DENY) {
        if (confirm(kind, extension, permissions, origins)) AllowOrDeny.ALLOW else AllowOrDeny.DENY
    }

    private fun installError(code: Int): String = when (code) {
        WebExtension.InstallException.ErrorCodes.ERROR_USER_CANCELED -> "Instalação cancelada."
        WebExtension.InstallException.ErrorCodes.ERROR_NETWORK_FAILURE -> "Sem conexão com a loja. Tente de novo."
        WebExtension.InstallException.ErrorCodes.ERROR_SIGNEDSTATE_REQUIRED -> "O pacote não é assinado pela Mozilla."
        else -> "A extensão não pôde ser instalada (código $code)."
    }

    private companion object {
        const val STORE = "https://addons.mozilla.org/"
    }
}
