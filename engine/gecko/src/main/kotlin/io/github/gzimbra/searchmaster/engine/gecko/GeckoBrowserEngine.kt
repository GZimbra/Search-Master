package io.github.gzimbra.searchmaster.engine.gecko

import android.content.Context
import io.github.gzimbra.searchmaster.engine.BrowserEngine
import io.github.gzimbra.searchmaster.engine.EngineHost
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.EngineViewRenderer
import io.github.gzimbra.searchmaster.engine.LoginStorage

class GeckoBrowserEngine(context: Context, private val logins: LoginStorage? = null) : BrowserEngine {
    private val appContext = context.applicationContext
    private val runtime by lazy { GeckoRuntimeProvider.get(appContext, logins) }

    override var host: EngineHost? = null

    override fun createSession(private: Boolean): EngineSession =
        GeckoEngineSession(runtime, private, appContext, { host })

    override val viewRenderer: EngineViewRenderer = GeckoViewRenderer
}
