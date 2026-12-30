package io.github.gzimbra.searchmaster.engine.gecko

import android.content.Context
import io.github.gzimbra.searchmaster.engine.BrowserEngine
import io.github.gzimbra.searchmaster.engine.EngineHost
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.EngineViewRenderer
import io.github.gzimbra.searchmaster.engine.LoginStorage
import io.github.gzimbra.searchmaster.engine.PanelData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class GeckoBrowserEngine(
    context: Context,
    private val logins: LoginStorage? = null,
    private val panelData: PanelData? = null
) : BrowserEngine {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val runtime by lazy { GeckoRuntimeProvider.get(appContext, logins) }

    /** Junto do runtime: proteções e coletor valem desde a primeira página. */
    private val monitor: GeckoMonitor by lazy {
        GeckoMonitor(appContext, runtime, panelData, scope, { host }) { open -> newSession(false, open) }
            .also { it.start() }
    }

    override var host: EngineHost? = null

    override fun createSession(private: Boolean): EngineSession = newSession(private, openNow = true)

    private fun newSession(private: Boolean, openNow: Boolean): GeckoEngineSession =
        GeckoEngineSession(runtime, private, appContext, { host }, monitor, openNow)

    override suspend fun securityPanelUrl(pageUrl: String): String? = monitor.panelUrl(pageUrl)

    override val viewRenderer: EngineViewRenderer = GeckoViewRenderer
}
