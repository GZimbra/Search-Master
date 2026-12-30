package io.github.gzimbra.searchmaster.engine.gecko

import android.content.Context
import android.net.Uri
import android.util.Log
import io.github.gzimbra.searchmaster.engine.EngineHost
import io.github.gzimbra.searchmaster.engine.PanelData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.StorageController
import org.mozilla.geckoview.WebExtension

/**
 * Painel de segurança: extensão embutida (assets/extensions/monitor) que coleta o tráfego em memória e
 * desenha a tela. Esta classe a instala e responde aos pedidos que dependem do app. Main thread.
 */
internal class GeckoMonitor(
    context: Context,
    private val runtime: GeckoRuntime,
    private val data: PanelData?,
    private val scope: CoroutineScope,
    private val host: () -> EngineHost?,
    newSession: (open: Boolean) -> GeckoEngineSession
) {
    private val protections = GeckoProtections(context)
    private val extensions = GeckoExtensions(runtime, scope, host, newSession)
    private val baseUrl = CompletableDeferred<String?>()
    private var port: WebExtension.Port? = null

    /** Abas já mostradas, a mais recente por último. A janela de uma extensão age na última com site. */
    private val shown = LinkedHashSet<GeckoEngineSession>()

    private val messages = object : WebExtension.MessageDelegate {
        override fun onMessage(
            nativeApp: String,
            message: Any,
            sender: WebExtension.MessageSender
        ): GeckoResult<Any>? {
            // Só páginas da própria extensão. Script injetado em site não fala com o app.
            val trusted = sender.environmentType == WebExtension.MessageSender.ENV_TYPE_EXTENSION
            val text = (message as? String)?.takeIf { trusted } ?: return null
            return scope.geckoResult<Any>("""{"error":"Falha no app"}""") { answer(text) }
        }

        override fun onConnect(newPort: WebExtension.Port) {
            if (newPort.sender.environmentType == WebExtension.MessageSender.ENV_TYPE_EXTENSION) port = newPort
        }
    }

    fun start() {
        protections.apply(runtime)
        scope.launch {
            val url = runCatching {
                val controller = runtime.webExtensionController
                val extension = checkNotNull(controller.ensureBuiltIn(LOCATION, ID).await())
                extension.setMessageDelegate(messages, NATIVE_APP)
                if (extension.metaData.allowedInPrivateBrowsing) {
                    extension.metaData.baseUrl
                } else {
                    val allowed = controller.setAllowedInPrivateBrowsing(extension, true).await() ?: extension
                    allowed.setMessageDelegate(messages, NATIVE_APP)
                    allowed.metaData.baseUrl
                }
            }.onFailure { Log.e(TAG, "Painel de segurança não carregou", it) }.getOrNull()
            baseUrl.complete(url)
            runCatching { extensions.start() }.onFailure { Log.e(TAG, "Extensões não carregaram", it) }
        }
    }

    suspend fun panelUrl(pageUrl: String): String? {
        val base = withTimeoutOrNull(READY_TIMEOUT_MS) { baseUrl.await() } ?: return null
        return "${base}panel.html#u=${Uri.encode(pageUrl)}"
    }

    /** A sessão passou a ser a aba visível. */
    fun onShown(session: GeckoEngineSession) {
        shown.removeAll { it.closed }
        shown.lastOrNull()?.takeIf { it !== session }?.let { setActive(it, false) }
        shown.remove(session)
        shown.add(session)
        setActive(session, true)
    }

    private fun setActive(session: GeckoEngineSession, active: Boolean) {
        if (!session.closed) runtime.webExtensionController.setTabActive(session.geckoSession.value, active)
    }

    /** O motor barrou um rastreador antes da rede: o coletor não o veria sozinho. */
    fun onBlocked(pageUrl: String, event: ContentBlocking.BlockEvent) {
        val flags = event.antiTrackingCategory
        val category = CATEGORIES.firstOrNull { (flag, _) -> (flags and flag) != 0 }?.second ?: return
        val json = JSONObject().put("type", "blocked").put("uri", event.uri).put("page", pageUrl)
        port?.postMessage(json.put("category", category))
    }

    private suspend fun answer(text: String): String = runCatching {
        val request = JSONObject(text)
        val result = run(request.getString("command"), request.optJSONObject("args") ?: JSONObject())
        JSONObject().put("result", result).toString()
    }.getOrElse { e -> JSONObject().put("error", e.message ?: e.javaClass.simpleName).toString() }

    private suspend fun run(command: String, args: JSONObject): Any = when (command) {
        "info" -> JSONObject().put("theme", JSONObject(data?.themeColors().orEmpty()))

        "protections.get" -> protections.toJson()

        "protections.set" -> {
            require(protections.set(args.getString("id"), args.get("value"))) { "Opção inválida." }
            protections.apply(runtime)
            true
        }

        "data.summary" -> storedData()

        "data.clear" -> clear(args.getString("id"), args.optString("host"))

        "ext.list" -> extensions.toJson()

        "ext.install" -> {
            extensions.install(args.getString("url"))
            true
        }

        "ext.action" -> {
            if (args.getString("action") == "open") activateLastSite()
            extensions.run(args.getString("id"), args.getString("action"))
            true
        }

        "save" -> {
            val name = args.getString("name").replace(Regex("[^\\w.\\-]"), "_").take(MAX_NAME)
            val saved = host()?.saveText(name, args.getString("mime"), args.getString("text")) == true
            check(saved) { "O app não conseguiu gravar o arquivo." }
            true
        }

        else -> throw IllegalArgumentException("Comando desconhecido.")
    }

    /** Aberta pelo painel, a janela da extensão mostraria o próprio painel; aponta para o último site. */
    private fun activateLastSite() {
        shown.lastOrNull { !it.closed && it.state.value.url.startsWith("http") }?.let(::onShown)
    }

    private suspend fun storedData(): JSONArray {
        val array = JSONArray()
        data?.storedData().orEmpty().forEach { d ->
            val json = JSONObject().put("id", d.id).put("label", d.label).put("text", d.text).put("detail", d.detail)
            array.put(json.put("count", d.count).put("clearable", d.clearable).put("warning", d.warning))
        }
        return array
            .put(
                JSONObject().put("id", SITES).put("label", "Cookies e dados de todos os sites").put("clearable", true)
                    .put("text", "O que os sites guardaram para lembrar de você. Veja um por um em Cookies.")
                    .put("warning", "Você sai de todas as contas.")
            )
            .put(
                JSONObject().put("id", CACHE).put("label", "Arquivos temporários").put("clearable", true)
                    .put("text", "Cópias de imagens e páginas que deixam a navegação mais rápida.")
                    .put("warning", "Os sites abrem um pouco mais devagar na próxima visita.")
            )
    }

    private suspend fun clear(id: String, host: String): Boolean {
        val storage = runtime.storageController
        when (id) {
            SITES -> storage.clearData(StorageController.ClearFlags.SITE_DATA).await()

            CACHE -> storage.clearData(StorageController.ClearFlags.ALL_CACHES).await()

            "site" -> {
                require(host.isNotEmpty()) { "Site não informado." }
                storage.clearDataFromBaseDomain(host, StorageController.ClearFlags.SITE_DATA).await()
            }

            else -> require(data?.clear(id) == true) { "Item desconhecido." }
        }
        return true
    }

    private companion object {
        const val TAG = "GeckoMonitor"
        const val ID = "monitor@searchmaster"
        const val LOCATION = "resource://android/assets/extensions/monitor/"
        const val NATIVE_APP = "browser"
        const val READY_TIMEOUT_MS = 10_000L
        const val MAX_NAME = 120
        const val SITES = "sites"
        const val CACHE = "cache"

        /** Nomes que core.js (fromEngine) entende. */
        val CATEGORIES = listOf(
            ContentBlocking.AntiTracking.CRYPTOMINING to "cryptomining",
            ContentBlocking.AntiTracking.FINGERPRINTING to "fingerprinting",
            ContentBlocking.AntiTracking.STP to "social",
            ContentBlocking.AntiTracking.SOCIAL to "social",
            ContentBlocking.AntiTracking.AD to "tracking_ad",
            ContentBlocking.AntiTracking.ANALYTIC to "tracking_analytics",
            ContentBlocking.AntiTracking.CONTENT to "tracking",
            ContentBlocking.AntiTracking.EMAIL to "emailtracking"
        )
    }
}
