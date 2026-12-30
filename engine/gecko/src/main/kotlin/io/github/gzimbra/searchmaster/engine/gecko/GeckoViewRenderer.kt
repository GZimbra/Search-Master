package io.github.gzimbra.searchmaster.engine.gecko

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.EngineViewRenderer
import org.mozilla.geckoview.GeckoView

/** NeonPalette.Void; engine:gecko não depende do designsystem. */
private const val COVER_COLOR = 0xFF000000.toInt()

internal object GeckoViewRenderer : EngineViewRenderer {
    @Composable
    override fun Render(session: EngineSession, modifier: Modifier) {
        val gecko = session as GeckoEngineSession
        val geckoSession by gecko.geckoSession.collectAsState()
        AndroidView(
            factory = { context -> GeckoView(context) },
            update = { view ->
                if (view.session !== geckoSession) {
                    detach(view)
                    view.releaseSession()
                    // Fundo do tema até o primeiro paint: evita o flash branco ao trocar de aba ou abrir página.
                    view.coverUntilFirstPaint(COVER_COLOR)
                    view.setSession(geckoSession)
                    view.tag = gecko
                    gecko.view = view
                    gecko.onShown()
                }
            },
            onRelease = { view ->
                detach(view)
                view.releaseSession()
            },
            modifier = modifier
        )
    }

    /** Desliga a sessão que estava nesta view, se ela ainda apontar para cá. */
    private fun detach(view: GeckoView) {
        val previous = view.tag as? GeckoEngineSession ?: return
        if (previous.view === view) previous.view = null
        view.tag = null
    }
}
