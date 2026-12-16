package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.unit.dp
import io.github.gzimbra.searchmaster.designsystem.LocalReduceMotion
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.reduceMotion
import io.github.gzimbra.searchmaster.designsystem.rememberLoopPhase
import io.github.gzimbra.searchmaster.designsystem.scaledDuration
import io.github.gzimbra.searchmaster.designsystem.tweenMotion

private const val PERCENT = 100f
private const val SHIMMER_PERIOD_MS = 1_200
private const val GLOW_ALPHA = 0.35f

/**
 * Linha de progresso com gradiente correndo e halo. Avança animado, volta a zero sem animação
 * (página nova), e some em fade ao terminar. Altura fixa: não empurra o layout.
 */
@Composable
internal fun LoadProgress(isLoading: Boolean, progress: Int, modifier: Modifier = Modifier) {
    val fraction = remember { Animatable(0f) }
    val reduce = reduceMotion()
    LaunchedEffect(progress, isLoading) {
        val target = if (isLoading) progress / PERCENT else 1f
        if (target < fraction.value ||
            reduce
        ) {
            fraction.snapTo(target)
        } else {
            fraction.animateTo(target, tween(scaledDuration(Motion.MEDIUM)))
        }
    }
    val alpha by animateFloatAsState(if (isLoading) 1f else 0f, tweenMotion(Motion.SLOW), label = "progress-alpha")
    val phase by rememberLoopPhase(SHIMMER_PERIOD_MS, "progress-shimmer", enabled = isLoading)

    Canvas(modifier.fillMaxWidth().height(6.dp)) {
        if (alpha <= 0f) return@Canvas
        val w = size.width * fraction.value
        val band = size.width / 2f
        val shift = phase * band * 2f
        val brush = Brush.linearGradient(
            NeonPalette.AccentLoop,
            start = Offset(shift, 0f),
            end = Offset(shift + band, 0f),
            tileMode = TileMode.Repeated
        )
        val line = 2.dp.toPx()
        val halo = Brush.verticalGradient(
            listOf(NeonPalette.Red.copy(alpha = (GLOW_ALPHA * NeonPalette.Glow).coerceAtMost(1f)), Color.Transparent)
        )
        drawRect(halo, size = Size(w, size.height), alpha = alpha)
        drawRect(brush, size = Size(w, line), alpha = alpha)
    }
}
