package io.github.gzimbra.searchmaster.engine.gecko

import android.content.Context
import androidx.annotation.MainThread
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/**
 * Um GeckoRuntime por processo. Criar dois derruba o app, então a criação é centralizada aqui
 * e preguiçosa: os processos de conteúdo do Gecko também rodam Application.onCreate e não
 * podem criar runtime.
 */
object GeckoRuntimeProvider {
    @Volatile
    private var runtime: GeckoRuntime? = null

    @MainThread
    fun get(context: Context): GeckoRuntime = runtime ?: synchronized(this) {
        runtime ?: GeckoRuntime.create(context.applicationContext, buildSettings()).also { runtime = it }
    }

    // Fase 3: HTTPS-Only, ETP strict, TRR, fingerprinting. Validar nomes na javadoc da versão fixada.
    private fun buildSettings(): GeckoRuntimeSettings = GeckoRuntimeSettings.Builder()
        .aboutConfigEnabled(false)
        .build()
}
