package io.github.gzimbra.searchmaster.engine

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** Desenha uma [EngineSession] dentro de Compose (implementação usa AndroidView). */
fun interface EngineViewRenderer {
    @Composable
    fun Render(session: EngineSession, modifier: Modifier)
}

val LocalBrowserEngine = staticCompositionLocalOf<BrowserEngine> {
    error("BrowserEngine não fornecido. Envolva a UI em CompositionLocalProvider(LocalBrowserEngine provides ...).")
}
