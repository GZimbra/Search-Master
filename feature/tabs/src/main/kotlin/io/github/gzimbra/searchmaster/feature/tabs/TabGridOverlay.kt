package io.github.gzimbra.searchmaster.feature.tabs

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import kotlinx.coroutines.launch

/** Aba sem foto: o painel se dissolve nesta fração final do caminho e revela a página embaixo. */
private const val DISSOLVE_SPAN = 0.6f

/**
 * Grade de abas por cima do navegador, com a página voando entre a tela cheia e o card. A foto é
 * desenhada pelo Compose; a superfície do motor fica parada embaixo (ela ignora alpha e escala).
 */
@Composable
fun TabGridOverlay(
    open: Boolean,
    tabManager: TabManager,
    transition: TabTransition,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    LaunchedEffect(open) {
        val selected = tabManager.state.value.selected
        if (open) {
            // Em outro escopo: a miniatura chega ao card mesmo se a foto passar do tempo de espera.
            val capture = if (transition.reveal.value == 0f) {
                scope.launch { tabManager.captureSelected(transition.pageCapture) }
            } else {
                null
            }
            transition.open(selected?.id, tabManager::imageOf, capture)
        } else {
            transition.close(selected?.id, tabManager::imageOf) {
                val session = selected?.session ?: return@close
                if (!UrlDisplay.isHome(session.state.value.url)) {
                    // Dois quadros: o renderer liga a sessão nova na view antes de esperar a pintura.
                    withFrameNanos { }
                    withFrameNanos { }
                    session.awaitFirstPaint()
                }
            }
            tabManager.releaseFullShot()
        }
    }
    Box(modifier.fillMaxSize().onGloballyPositioned { transition.anchors.root = it }) {
        if (transition.gridVisible) {
            TabsScreen(
                tabManager = tabManager,
                transition = transition,
                onSelect = { id ->
                    tabManager.select(id)
                    onDismiss()
                },
                onClose = {
                    tabManager.close(it)
                    if (tabManager.state.value.tabs.isEmpty()) tabManager.open(UrlDisplay.HOME_URL)
                },
                onNewTab = { private ->
                    tabManager.open(UrlDisplay.HOME_URL, private = private)
                    onDismiss()
                },
                onDismiss = onDismiss
            )
        }
        if (transition.hero != null) HeroLayer(transition)
    }
}

/** Só fase de desenho: nenhum layout ou recomposição por quadro. */
@Composable
private fun HeroLayer(transition: TabTransition) {
    val clip = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val rect = transition.heroRect() ?: return@Canvas
        val progress = transition.reveal.value.coerceIn(0f, 1f)
        val hero = transition.hero
        val image = hero?.image
        // Saindo de um botão em pílula, começa em pílula.
        val corner = if (hero?.tint != null) (hero.card?.height ?: 0f) / 2f else PreviewCorner.toPx()
        val radius = CornerRadius(corner * progress)
        if (image == null) {
            val alpha = (progress / DISSOLVE_SPAN).coerceAtMost(1f)
            val fill = lerp(NeonPalette.Panel, hero?.tint ?: NeonPalette.Panel, progress)
            drawRoundRect(fill, rect.topLeft, rect.size, radius, alpha = alpha)
        } else {
            clip.rewind()
            clip.addRoundRect(RoundRect(rect, radius))
            clipPath(clip) { drawCropped(image, rect, transition.heroAlpha.value) }
        }
    }
}

/** Mesmo corte da miniatura do card (preenche, preso no topo): pousa sem salto. */
private fun DrawScope.drawCropped(image: ImageBitmap, rect: Rect, alpha: Float) {
    val scale = maxOf(rect.width / image.width, rect.height / image.height)
    withTransform({
        translate(rect.left + (rect.width - image.width * scale) / 2f, rect.top)
        scale(scale, scale, Offset.Zero)
    }) { drawImage(image, alpha = alpha) }
}
