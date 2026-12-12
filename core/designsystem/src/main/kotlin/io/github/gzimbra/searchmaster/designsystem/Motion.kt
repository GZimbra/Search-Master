package io.github.gzimbra.searchmaster.designsystem

import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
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

    fun <T> bouncy(): FiniteAnimationSpec<T> = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)

    fun <T> smooth(): FiniteAnimationSpec<T> = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)
}

/** [spec] ou corte seco, conforme [LocalReduceMotion]. */
@Composable
fun <T> motion(spec: FiniteAnimationSpec<T>): FiniteAnimationSpec<T> = if (LocalReduceMotion.current) snap() else spec

@Composable
fun <T> tweenMotion(durationMillis: Int = Motion.MEDIUM): FiniteAnimationSpec<T> = motion(tween(durationMillis))

/**
 * Fase 0..1 em loop linear. Com movimento reduzido devolve um estado fixo e não agenda frames:
 * zero custo de CPU/GPU com a tela parada.
 */
@Composable
fun rememberLoopPhase(periodMillis: Int, label: String, enabled: Boolean = true): State<Float> {
    if (LocalReduceMotion.current || !enabled) return remember { mutableFloatStateOf(0f) }
    val transition: InfiniteTransition = rememberInfiniteTransition(label)
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(periodMillis, easing = LinearEasing), RepeatMode.Restart),
        label = label
    )
}
