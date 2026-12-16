package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val AURORA_PERIOD_MS = 18_000

/** Órbita lenta (18 s por volta): 30 quadros/s são indistinguíveis de 120 e custam 1/4 da GPU. */
private const val AURORA_FPS = 30
private const val GRID_STEP_DP = 28f
private const val BLOB_ALPHA = 0.22f
private val GridLine = Color(0x0DFFFFFF)

/** Posições relativas (0..1) ao tamanho da tela; órbita em torno de (x, y). */
private class Blob(
    /** Lida na hora de montar o cache: troca de tema refaz o pincel. */
    val color: () -> Color,
    val x: Float,
    val y: Float,
    val orbitX: Float,
    val orbitY: Float,
    val radius: Float,
    val shift: Float
)

private val Blobs = listOf(
    Blob({ NeonPalette.Red }, x = 0.2f, y = 0.18f, orbitX = 0.08f, orbitY = 0.05f, radius = 0.65f, shift = 0f),
    Blob({ NeonPalette.Crimson }, x = 0.85f, y = 0.45f, orbitX = 0.06f, orbitY = 0.07f, radius = 0.7f, shift = 2.1f),
    Blob({ NeonPalette.Ember }, x = 0.35f, y = 0.95f, orbitX = 0.07f, orbitY = 0.04f, radius = 0.6f, shift = 4.2f)
)

/**
 * Fundo vivo: três manchas de luz em órbita lenta sobre grade técnica, nas cores e no estilo
 * ([BackdropStyle]) do tema. Gradientes e a grade (um único Path) são montados uma vez por tamanho
 * e tema; por quadro só muda a translação das manchas, sem alocar nada. Parado quando o sistema
 * ou o estilo de animação pedem menos movimento.
 */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier) {
    val backdrop = NeonPalette.spec.backdrop
    val blobs = backdrop == BackdropStyle.Aurora || backdrop == BackdropStyle.Glow
    val grid = backdrop == BackdropStyle.Aurora || backdrop == BackdropStyle.Grid
    val phase = rememberLoopPhase(AURORA_PERIOD_MS, "aurora", enabled = blobs, maxFps = AURORA_FPS)
    Spacer(
        modifier.drawWithCache {
            val base = Brush.verticalGradient(listOf(NeonPalette.Deep, NeonPalette.Void))
            val radii = Blobs.map { size.minDimension * it.radius }
            val alpha = (BLOB_ALPHA * NeonPalette.Glow).coerceIn(0f, 1f)
            // Gradiente centrado na origem; a posição vem de translate() a cada quadro.
            val brushes = Blobs.mapIndexed { i, b ->
                Brush.radialGradient(listOf(b.color().copy(alpha = alpha), Color.Transparent), Offset.Zero, radii[i])
            }
            val lines = if (grid) gridPath(GRID_STEP_DP * density) else null
            val hairline = Stroke(width = 1f)
            onDrawBehind {
                drawRect(base)
                if (blobs && alpha > 0f) {
                    val t = phase.value * 2f * PI.toFloat()
                    Blobs.forEachIndexed { i, b ->
                        val cx = size.width * (b.x + b.orbitX * cos(t + b.shift))
                        val cy = size.height * (b.y + b.orbitY * sin(t + b.shift))
                        translate(cx, cy) { drawCircle(brushes[i], radii[i], Offset.Zero) }
                    }
                }
                if (lines != null) drawPath(lines, GridLine, style = hairline)
            }
        }
    )
}

private fun CacheDrawScope.gridPath(step: Float) = Path().apply {
    var x = 0f
    while (x < size.width) {
        moveTo(x, 0f)
        lineTo(x, size.height)
        x += step
    }
    var y = 0f
    while (y < size.height) {
        moveTo(0f, y)
        lineTo(size.width, y)
        y += step
    }
}
