package io.github.gzimbra.searchmaster.engine.gecko

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.mozilla.geckoview.GeckoResult

/** Espera um [GeckoResult] numa coroutine. Chamar de uma thread com Looper (a main serve). */
internal suspend fun <T> GeckoResult<T>.await(): T? = suspendCancellableCoroutine { cont ->
    accept(
        { value -> if (cont.isActive) cont.resume(value) },
        { error -> if (cont.isActive) cont.resumeWithException(error ?: IllegalStateException("Falha no motor")) }
    )
}

/** Devolve ao Gecko o resultado de uma coroutine. Exceção vira [fallback]. */
internal fun <T : Any> CoroutineScope.geckoResult(fallback: T, block: suspend () -> T): GeckoResult<T> {
    val result = GeckoResult<T>()
    launch { result.complete(runCatching { block() }.getOrDefault(fallback)) }
    return result
}
