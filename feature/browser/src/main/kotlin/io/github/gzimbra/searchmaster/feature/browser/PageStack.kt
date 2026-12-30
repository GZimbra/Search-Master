package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntSize
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.LocalBrowserEngine
import io.github.gzimbra.searchmaster.feature.tabs.Tab
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import io.github.gzimbra.searchmaster.feature.tabs.TabTransition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val NEW_TAB_CAPTURE_MS = 80L
private const val ENTER_FADE_SPAN = 0.6f
private const val ENTER_RISE = 0.18f
private const val ENTER_SCALE_FROM = 0.9f

/** Camadas da página, de baixo para cima: motor, foto da aba anterior (só na troca), página inicial. */
@Composable
internal fun PageStack(
    tab: Tab,
    isHome: Boolean,
    transition: TabTransition,
    quickLinks: QuickLinksStore,
    onOpen: (String) -> Unit
) {
    val session = tab.session
    val homeLayer = rememberGraphicsLayer()
    SideEffect { transition.pageCapture = { capturePage(session, homeLayer) } }
    LocalBrowserEngine.current.viewRenderer.Render(session, Modifier.fillMaxSize())
    // Aba nova entrando: a página anterior fica atrás dela, em vez de um corte para preto.
    transition.underlay?.let {
        Image(it, null, Modifier.fillMaxSize(), Alignment.TopCenter, ContentScale.Crop)
    }
    // Por aba: trocar de aba não dispara o fade da página inicial de uma aba para a outra.
    key(tab.id) {
        HomeOverlay(
            visible = isHome,
            isPrivate = tab.isPrivate,
            quickLinks = quickLinks,
            onOpen = onOpen,
            modifier = Modifier.enterTransform { transition.enterProgress(tab.id) }.recordInto(homeLayer)
        )
    }
}

@Composable
private fun HomeOverlay(
    visible: Boolean,
    isPrivate: Boolean,
    quickLinks: QuickLinksStore,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tweenMotion(Motion.SLOW)),
        exit = fadeOut(tweenMotion(Motion.MEDIUM))
    ) {
        HomePage(onOpen = onOpen, isPrivate = isPrivate, quickLinks = quickLinks, modifier = modifier)
    }
}

/**
 * Abre a aba nova por cima da foto da atual. A foto leva um ou dois quadros; passou de
 * [NEW_TAB_CAPTURE_MS], a aba abre sem ela e a miniatura chega depois.
 */
internal fun openTab(tabManager: TabManager, transition: TabTransition, scope: CoroutineScope, private: Boolean) {
    val shot = scope.async(start = CoroutineStart.UNDISPATCHED) { tabManager.captureSelected(transition.pageCapture) }
    scope.launch {
        val previous = withTimeoutOrNull(NEW_TAB_CAPTURE_MS) { shot.await() }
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
