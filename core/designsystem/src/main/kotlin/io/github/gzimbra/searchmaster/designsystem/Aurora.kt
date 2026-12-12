package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val AURORA_PERIOD_MS = 18_000
private const val GRID_STEP_DP = 28f
private const val BLOB_ALPHA = 0.28f
private val GridLine = Color(0x0DFFFFFF)

/** Posições relativas (0..1) ao tamanho da tela; órbita em torno de (x, y). */
private class Blob(
    val color: Color,
    val x: Float,
    val y: Float,
    val orbitX: Float,
    val orbitY: Float,
    val radius: Float,
    val shift: Float
)

private val Blobs = listOf(
    Blob(NeonPalette.Cyan, x = 0.2f, y = 0.18f, orbitX = 0.08f, orbitY = 0.05f, radius = 0.65f, shift = 0f),
    Blob(NeonPalette.Violet, x = 0.85f, y = 0.45f, orbitX = 0.06f, orbitY = 0.07f, radius = 0.7f, shift = 2.1f),
    Blob(NeonPalette.Magenta, x = 0.35f, y = 0.95f, orbitX = 0.07f, orbitY = 0.04f, radius = 0.6f, shift = 4.2f)
)

/**
 * Fundo vivo: três manchas de luz em órbita lenta sobre grade técnica. Só gradientes radiais e
 * linhas, sem blur nem bitmap. Parado quando o sistema pede menos movimento.
 */
@Composable
fun AuroraBackground(modifier: Modifier = Modifier) {
    val phase by rememberLoopPhase(AURORA_PERIOD_MS, "aurora")
    Canvas(modifier) {
        drawRect(Brush.verticalGradient(listOf(NeonPalette.Deep, NeonPalette.Void)))
        val t = phase * 2f * PI.toFloat()
        Blobs.forEach { b ->
            val pos = Offset(b.x + b.orbitX * cos(t + b.shift), b.y + b.orbitY * sin(t + b.shift))
            blob(b.color, pos, b.radius)
        }
        grid()
    }
}

private fun DrawScope.blob(color: Color, rel: Offset, radiusRel: Float) {
    val c = Offset(size.width * rel.x, size.height * rel.y)
    val r = size.minDimension * radiusRel
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = BLOB_ALPHA), Color.Transparent), c, r), r, c)
}

private fun DrawScope.grid() {
    val step = GRID_STEP_DP * density
    var x = 0f
    while (x < size.width) {
        drawLine(GridLine, Offset(x, 0f), Offset(x, size.height))
        x += step
    }
    var y = 0f
    while (y < size.height) {
        drawLine(GridLine, Offset(0f, y), Offset(size.width, y))
        y += step
    }
}
