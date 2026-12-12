package io.github.gzimbra.searchmaster.engine.gecko

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.EngineViewRenderer
import org.mozilla.geckoview.GeckoView

internal object GeckoViewRenderer : EngineViewRenderer {
    @Composable
    override fun Render(session: EngineSession, modifier: Modifier) {
        val gecko = session as GeckoEngineSession
        val geckoSession by gecko.geckoSession.collectAsState()
        AndroidView(
            factory = { context -> GeckoView(context) },
            update = { view ->
                if (view.session !== geckoSession) {
                    view.releaseSession()
                    view.setSession(geckoSession)
                }
            },
            onRelease = { view -> view.releaseSession() },
            modifier = modifier
        )
    }
}
