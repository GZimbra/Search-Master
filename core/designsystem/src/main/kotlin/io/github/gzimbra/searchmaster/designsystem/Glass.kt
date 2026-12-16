package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * "Vidro" sem blur: preenchimento translúcido em gradiente + filete de luz na borda.
 * Blur real do conteúdo atrás é inviável sobre a SurfaceView do motor e custaria frames;
 * este efeito é só desenho de retângulo, custo desprezível.
 */
fun Modifier.glass(shape: Shape, strokeWidth: Dp = 1.dp): Modifier = this
    .background(Brush.verticalGradient(listOf(NeonPalette.GlassFillTop, NeonPalette.GlassFillBottom)), shape)
    .border(
        strokeWidth,
        Brush.verticalGradient(listOf(NeonPalette.GlassStroke, NeonPalette.GlassStrokeFaint)),
        shape
    )

/**
 * Borda neon com gradiente que gira em volta do contorno. [phase] e [alpha] são lidos só na fase
 * de desenho: animar não recompõe nem refaz layout.
 */
fun Modifier.neonBorder(
    shape: Shape,
    width: Dp = 1.5.dp,
    phase: () -> Float = { 0f },
    alpha: () -> Float = { 1f }
): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val stroke = Stroke(width.toPx())
    val radius = size.maxDimension / 2f
    // Lida aqui (cache): trocar o tema refaz o cache; por quadro nada é alocado além do pincel.
    val loop = NeonPalette.AccentLoop
    onDrawWithContent {
        drawContent()
        val a = alpha()
        if (a > 0f) {
            val angle = phase() * 2.0 * PI
            val d = Offset(cos(angle).toFloat() * radius, sin(angle).toFloat() * radius)
            val brush = Brush.linearGradient(loop, start = center - d, end = center + d)
            drawOutline(outline, brush, alpha = a, style = stroke)
        }
    }
}
