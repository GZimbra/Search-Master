package io.github.gzimbra.searchmaster.feature.tabs

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.LayoutCoordinates
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.springMotion
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull

/** Fim da mola em ~2 px numa tela de 1080: sem o salto final do limiar padrão (1%). */
private const val SETTLE_THRESHOLD = 0.002f

/** Quanto o movimento espera pela foto da página. Passou disso, sai com a última miniatura. */
private const val CAPTURE_TIMEOUT_MS = 120L

/** Tempo máximo segurando a foto por cima até a aba escolhida pintar o primeiro quadro. */
private const val FIRST_PAINT_TIMEOUT_MS = 300L
private const val MAX_LAYOUT_FRAMES = 4

private const val RIPPLE_STEP = 0.05f
private const val RIPPLE_MAX_CARDS = 6

/**
 * Página "voando" entre a tela cheia e o card. [card] null = ainda esperando a grade ser medida.
 * [tint] = cor do botão de onde a aba nova cresce.
 */
internal data class Hero(val id: String, val image: ImageBitmap?, val card: Rect?, val tint: Color? = null)

/**
 * Um valor só, [reveal] (0 = página, 1 = grade), move tudo na troca entre navegador e grade: a
 * foto da página, os outros cards, o fundo e as barras. Por isso o gesto pode ser revertido no
 * meio: a mola parte de onde está, com a velocidade que tem, em vez de cortar e recomeçar.
 * Usar só na main thread.
 */
@Stable
class TabTransition internal constructor(startOpen: Boolean) {
    internal val reveal = Animatable(if (startOpen) 1f else 0f)
    internal val heroAlpha = Animatable(1f)
    private val entering = Animatable(1f)

    internal var spec: FiniteAnimationSpec<Float> = snap()
    internal var fade: FiniteAnimationSpec<Float> = snap()

    internal var gridVisible by mutableStateOf(startOpen)
        private set
    internal var hero by mutableStateOf<Hero?>(null)
        private set
    internal var closing by mutableStateOf(false)
        private set

    /** Animatable zera a velocidade ao ser cancelado; guardada aqui para a reversão continuar dela. */
    private var velocity = 0f

    internal val anchors = TabAnchors()

    /** Área da página; o BrowserScreen mantém. */
    var page: LayoutCoordinates? by anchors::page

    /** Foto da página em resolução cheia, venha do motor ou do Compose (página inicial). */
    var pageCapture: suspend () -> ImageBitmap? = { null }

    /** Aba anterior, viva atrás da nova enquanto ela entra. */
    var enteringOver by mutableStateOf<Tab?>(null)
        private set
    private var enteringId by mutableStateOf<String?>(null)

    /** Progresso de entrada da aba [id]: 1 = parada no lugar. Ler na fase de desenho. */
    fun enterProgress(id: String): Float = if (id == enteringId) entering.value else 1f

    /** Posição atual da página em voo; null = nada a desenhar. */
    internal fun heroRect(): Rect? = hero?.card?.let { lerp(anchors.pageRect(), it, reveal.value.coerceAtLeast(0f)) }

    internal suspend fun open(id: String?, image: (String) -> ImageBitmap?, capture: Job?) {
        closing = false
        if (id != null && hero?.id != id) hero = Hero(id, null, null)
        gridVisible = true
        heroAlpha.snapTo(1f)
        // A grade é composta aqui, ainda invisível: o quadro pesado passa antes do movimento.
        if (capture != null) withTimeoutOrNull(CAPTURE_TIMEOUT_MS) { capture.join() }
        if (id != null) hero = Hero(id, image(id), hero?.card ?: awaitAnchor(id) ?: anchors.fallbackRect())
        animateReveal(1f)
        hero = null
    }

    internal suspend fun close(id: String?, image: (String) -> ImageBitmap?, pageReady: suspend () -> Unit) {
        val origin = anchors.takeLaunch()
        if (!gridVisible && hero == null) return
        closing = true
        if (id != null && hero?.id != id) {
            // Outra aba escolhida com a grade ainda chegando: a grade termina de chegar neste quadro.
            if (reveal.value < 1f) reveal.snapTo(1f)
            hero = Hero(
                id = id,
                image = image(id).takeIf { origin == null },
                card = origin?.rect ?: anchors.rectOf(id) ?: anchors.fallbackRect(),
                tint = origin?.color
            )
            heroAlpha.snapTo(1f)
            if (origin != null) awaitComposition()
        }
        animateReveal(0f)
        gridVisible = false
        if (hero?.image != null) {
            withTimeoutOrNull(FIRST_PAINT_TIMEOUT_MS) { pageReady() }
            heroAlpha.animateTo(0f, fade)
        }
        hero = null
        closing = false
    }

    /** Aba nova aberta de dentro do navegador: sobe por cima da página anterior, sem esperar nada. */
    suspend fun enterTab(previous: Tab?, open: () -> String) {
        entering.snapTo(0f)
        val id = open()
        enteringOver = previous
        enteringId = id
        try {
            awaitComposition()
            entering.animateTo(1f, spec)
        } finally {
            // Outra aba nova pode ter assumido o lugar no meio do caminho.
            if (enteringId == id) {
                enteringId = null
                enteringOver = null
            }
        }
    }

    /** A aba nova é criada e composta num quadro longo: passa parado, senão come o começo do movimento. */
    private suspend fun awaitComposition() = repeat(2) { withFrameNanos { } }

    private suspend fun animateReveal(target: Float) {
        reveal.animateTo(target, spec, initialVelocity = velocity) { this@TabTransition.velocity = velocity }
        velocity = 0f
    }

    /** O card só tem posição depois do primeiro layout da grade. */
    private suspend fun awaitAnchor(id: String): Rect? {
        repeat(MAX_LAYOUT_FRAMES) {
            anchors.rectOf(id)?.let { return it }
            withFrameNanos { }
        }
        return anchors.rectOf(id)
    }
}

@Composable
fun rememberTabTransition(startOpen: Boolean): TabTransition {
    val transition = remember { TabTransition(startOpen) }
    val spec = springMotion(visibilityThreshold = SETTLE_THRESHOLD)
    val fade = tweenMotion<Float>(Motion.FAST)
    SideEffect {
        transition.spec = spec
        transition.fade = fade
    }
    return transition
}

/**
 * Progresso de um card a [distance] posições da aba em foco: a grade se abre em onda a partir
 * dela. Deriva de [reveal], então volta pelo mesmo caminho ao fechar.
 */
internal fun cardReveal(reveal: Float, distance: Int): Float {
    val delay = distance.coerceIn(0, RIPPLE_MAX_CARDS) * RIPPLE_STEP
    return ((reveal - delay) / (1f - delay)).coerceAtLeast(0f)
}
