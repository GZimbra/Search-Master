package io.github.gzimbra.searchmaster.designsystem

import android.provider.Settings
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.platform.LocalContext

/** true quando o usuário pediu menos movimento. Animações infinitas ficam paradas e transições viram corte seco. */
val LocalReduceMotion = staticCompositionLocalOf { false }

@Composable
fun rememberSystemReduceMotion(): Boolean {
    val resolver = LocalContext.current.contentResolver
    return remember(resolver) {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
}

object Motion {
    const val FAST = 160
    const val MEDIUM = 280
    const val SLOW = 420
}

/** Sem animação nenhuma: pedido do sistema ou estilo "Desligado". */
@Composable
fun reduceMotion(): Boolean = LocalReduceMotion.current || NeonPalette.spec.motion == MotionStyle.Off

/** Animações em loop (aurora, bordas, reator) param no "Mínimo" e no "Desligado". */
@Composable
private fun loopsAllowed(): Boolean = !reduceMotion() && NeonPalette.spec.motion != MotionStyle.Minimal

/** Duração ajustada ao estilo e à velocidade escolhidos. */
fun scaledDuration(baseMillis: Int, spec: ThemeSpec = NeonPalette.spec): Int {
    val style = when (spec.motion) {
        MotionStyle.Snappy -> SNAPPY_FACTOR
        MotionStyle.Minimal -> MINIMAL_FACTOR
        MotionStyle.Bouncy -> BOUNCY_FACTOR
        else -> 1f
    }
    return (baseMillis * style / spec.speed).toInt().coerceAtLeast(1)
}

/** [spec] ou corte seco, conforme o pedido de menos movimento. */
@Composable
fun <T> motion(spec: FiniteAnimationSpec<T>): FiniteAnimationSpec<T> = if (reduceMotion()) snap() else spec

/** Tween com a duração e a curva do estilo escolhido. */
@Composable
fun <T> tweenMotion(durationMillis: Int = Motion.MEDIUM, easing: Easing = FastOutSlowInEasing): FiniteAnimationSpec<T> {
    if (reduceMotion()) return snap()
    val curve = if (NeonPalette.spec.motion == MotionStyle.Minimal) LinearOutSlowInEasing else easing
    return tween(scaledDuration(durationMillis), easing = curve)
}

/**
 * Mola do estilo escolhido. [playful] = elemento que pode quicar (toque, entrada de atalhos):
 * quica no "Suave" e no "Elástico"; o "Elástico" quica também no resto.
 * [visibilityThreshold] = distância do alvo em que a mola termina; null usa o padrão (0,01).
 */
@Composable
fun <T> springMotion(playful: Boolean = false, visibilityThreshold: T? = null): FiniteAnimationSpec<T> {
    val spec = NeonPalette.spec
    val speed2 = spec.speed * spec.speed
    return when {
        reduceMotion() -> snap()

        spec.motion == MotionStyle.Minimal -> tween(scaledDuration(Motion.FAST))

        spec.motion == MotionStyle.Snappy -> spring(
            Spring.DampingRatioNoBouncy,
            Spring.StiffnessMedium * speed2,
            visibilityThreshold
        )

        spec.motion == MotionStyle.Bouncy -> spring(
            BOUNCY_DAMPING,
            Spring.StiffnessMediumLow * speed2,
            visibilityThreshold
        )

        playful -> spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow * speed2, visibilityThreshold)

        else -> spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow * speed2, visibilityThreshold)
    }
}

private const val SNAPPY_FACTOR = 0.6f
private const val MINIMAL_FACTOR = 0.7f
private const val BOUNCY_FACTOR = 1.15f
private const val BOUNCY_DAMPING = 0.42f

/**
 * Fase 0..1 em loop linear, no ritmo da velocidade escolhida. Com movimento reduzido ou estilo
 * "Mínimo" devolve um estado fixo e não agenda frames: zero custo de CPU/GPU com a tela parada.
 */
@Composable
fun rememberLoopPhase(periodMillis: Int, label: String, enabled: Boolean = true, maxFps: Int = 0): State<Float> {
    val period = (periodMillis / NeonPalette.spec.speed).toInt().coerceAtLeast(1)
    return when {
        !loopsAllowed() || !enabled -> remember { mutableFloatStateOf(0f) }

        maxFps > 0 -> rememberThrottledPhase(period, maxFps)

        else -> rememberInfiniteTransition(label).animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(period, easing = LinearEasing), RepeatMode.Restart),
            label = label
        )
    }
}

/** Fase de borda neon: parada se o usuário desligou as bordas animadas. */
@Composable
fun rememberBorderPhase(periodMillis: Int, label: String, enabled: Boolean = true): State<Float> =
    rememberLoopPhase(periodMillis, label, enabled && NeonPalette.spec.animatedBorders)

/**
 * Fase em loop que só muda [maxFps] vezes por segundo. Para movimento lento de fundo (aurora):
 * a 120 Hz a tela inteira era redesenhada sem diferença visível; a 30 Hz sobra GPU para a página.
 */
@Composable
private fun rememberThrottledPhase(periodMillis: Int, maxFps: Int): State<Float> {
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(periodMillis, maxFps) {
        val step = 1_000L / maxFps
        var start = -1L
        var last = Long.MIN_VALUE
        while (true) {
            withFrameMillis { now ->
                if (start < 0) start = now - (phase.floatValue * periodMillis).toLong()
                if (now - last >= step) {
                    last = now
                    phase.floatValue = ((now - start) % periodMillis).toFloat() / periodMillis
                }
            }
        }
    }
    return phase
}
