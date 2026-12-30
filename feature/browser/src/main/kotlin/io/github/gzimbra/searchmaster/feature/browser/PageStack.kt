package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.LocalBrowserEngine
import io.github.gzimbra.searchmaster.engine.chromeSnapshot
import io.github.gzimbra.searchmaster.engine.chromeState
import io.github.gzimbra.searchmaster.feature.tabs.Tab
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import io.github.gzimbra.searchmaster.feature.tabs.TabTransition
import io.github.gzimbra.searchmaster.feature.tabs.TabsState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

private const val ENTER_FADE_SPAN = 0.6f
private const val ENTER_RISE = 0.18f
private const val ENTER_SCALE_FROM = 0.9f

/**
 * Camadas da página, de baixo para cima: motor e página inicial. Enquanto uma aba nova entra, a
 * anterior continua viva embaixo dela: nada a fotografar nem a esperar, e sem corte para preto.
 */
@Composable
internal fun PageStack(
    tabs: TabsState,
    tab: Tab,
    transition: TabTransition,
    quickLinks: QuickLinksStore,
    onOpen: (String) -> Unit
) {
    val under = transition.enteringOver?.takeIf { it in tabs.tabs && it != tab }
    LocalBrowserEngine.current.viewRenderer.Render((under ?: tab).session, Modifier.fillMaxSize())
    val wallpaper = rememberHomeWallpaper()
    // Os atalhos só entram um a um na abertura do app; depois a página inicial se move inteira.
    var greeted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { greeted = true }
    listOfNotNull(under, tab).forEach { layer ->
        // Por aba: trocar de aba não dispara o fade da página inicial de uma aba para a outra.
        key(layer.id) {
            val drawn = rememberGraphicsLayer()
            if (layer == tab) SideEffect { transition.pageCapture = { capturePage(tab.session, drawn) } }
            val chrome = remember(layer) { layer.session.chromeState() }
            val state by chrome.collectAsStateWithLifecycle(layer.session.chromeSnapshot())
            HomeOverlay(visible = UrlDisplay.isHome(state.url)) {
                HomePage(
                    onOpen = onOpen,
                    isPrivate = layer.isPrivate,
                    quickLinks = quickLinks,
                    wallpaper = wallpaper,
                    greet = !greeted,
                    modifier = Modifier.enterTransform { transition.enterProgress(layer.id) }.recordInto(drawn)
                )
            }
        }
    }
}

@Composable
private fun HomeOverlay(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tweenMotion(Motion.SLOW)),
        exit = fadeOut(tweenMotion(Motion.MEDIUM))
    ) { content() }
}

/** Abre a aba na hora, por cima da atual. A miniatura da atual é tirada enquanto a nova entra. */
internal fun openTab(tabManager: TabManager, transition: TabTransition, scope: CoroutineScope, private: Boolean) {
    val previous = tabManager.state.value.selected
    scope.launch(start = CoroutineStart.UNDISPATCHED) {
        tabManager.captureSelected(transition.pageCapture)
        tabManager.releaseFullShot()
    }
    scope.launch {
        transition.enterTab(previous) { tabManager.open(UrlDisplay.HOME_URL, private = private).id }
    }
}

/** A página inicial é Compose: o motor só vê about:blank, então a foto vem da camada dela. */
private suspend fun capturePage(session: EngineSession, homeLayer: GraphicsLayer): ImageBitmap? = when {
    !UrlDisplay.isHome(session.state.value.url) -> session.captureThumbnail(Int.MAX_VALUE)
    homeLayer.size == IntSize.Zero -> null
    else -> homeLayer.toImageBitmap()
}

/** Guarda o desenho em [layer] (para a foto) sem mudar o que aparece na tela. */
private fun Modifier.recordInto(layer: GraphicsLayer): Modifier = drawWithContent {
    layer.record { this@drawWithContent.drawContent() }
    drawLayer(layer)
}

/** Aba nova sobe, cresce e aparece num movimento só; parada, não custa nada. */
private fun Modifier.enterTransform(progress: () -> Float): Modifier = graphicsLayer {
    val p = progress()
    alpha = (p / ENTER_FADE_SPAN).coerceIn(0f, 1f)
    translationY = (1f - p) * size.height * ENTER_RISE
    val s = ENTER_SCALE_FROM + (1f - ENTER_SCALE_FROM) * p
    scaleX = s
    scaleY = s
}
