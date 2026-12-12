package io.github.gzimbra.searchmaster.engine.gecko

import io.github.gzimbra.searchmaster.engine.LoginStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.mozilla.geckoview.Autocomplete
import org.mozilla.geckoview.GeckoResult

/**
 * Ponte entre o [LoginStorage] do app e o preenchimento do Gecko. Com um login para o domínio,
 * o Gecko preenche sozinho; com vários, ele pede onLoginSelect ao PromptDelegate (ainda não
 * implementado: nesse caso nada é preenchido). Salvar senha nova (onLoginSave) também fica para depois.
 */
internal class GeckoLoginStorage(private val storage: LoginStorage) : Autocomplete.StorageDelegate {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onLoginFetch(domain: String): GeckoResult<Array<Autocomplete.LoginEntry>> {
        val result = GeckoResult<Array<Autocomplete.LoginEntry>>()
        scope.launch {
            val entries = runCatching { storage.loginsFor(domain) }.getOrDefault(emptyList()).map {
                Autocomplete.LoginEntry.Builder()
                    .guid(it.id)
                    .origin(it.origin)
                    .formActionOrigin(it.origin)
                    .username(it.username)
                    .password(it.password)
                    .build()
            }
            result.complete(entries.toTypedArray())
        }
        return result
    }
}
