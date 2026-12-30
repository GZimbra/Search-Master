package io.github.gzimbra.searchmaster

import io.github.gzimbra.searchmaster.engine.ExtensionPrompt
import kotlinx.coroutines.CompletableDeferred

/** Pedido de extensão e a resposta que o motor espera. */
class PendingPrompt(val prompt: ExtensionPrompt) {
    val answer = CompletableDeferred<Boolean>()
}
