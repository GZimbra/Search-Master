package io.github.gzimbra.searchmaster.engine.gecko

import android.content.Context
import androidx.annotation.MainThread
import io.github.gzimbra.searchmaster.engine.LoginStorage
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
    fun get(context: Context, logins: LoginStorage? = null): GeckoRuntime = runtime ?: synchronized(this) {
        runtime ?: GeckoRuntime.create(context.applicationContext, buildSettings()).also { rt ->
            logins?.let { rt.autocompleteStorageDelegate = GeckoLoginStorage(it) }
            runtime = rt
        }
    }

    // Fase 3: HTTPS-Only, ETP strict, TRR, fingerprinting. Validar nomes na javadoc da versão fixada.
    private fun buildSettings(): GeckoRuntimeSettings = GeckoRuntimeSettings.Builder()
        .aboutConfigEnabled(false)
        // O app é sempre escuro: sites com prefers-color-scheme entram no tema escuro também.
        .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
        // Preenche sozinho quando há exatamente um login salvo para o domínio.
        .loginAutofillEnabled(true)
        .build()
}
