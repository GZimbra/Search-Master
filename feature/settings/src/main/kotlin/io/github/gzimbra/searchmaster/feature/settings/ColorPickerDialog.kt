package io.github.gzimbra.searchmaster.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.gzimbra.searchmaster.designsystem.ColorMath
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.NeonPalette

private const val HUE_MAX = 360f
private const val HUE_STEPS = 12

/** Atalhos de cor: o resto se ajusta nos controles de matiz, saturação e brilho. */
private val Swatches = listOf(
    0xFFFF1E2D, 0xFFFF4081, 0xFFFF2BD6, 0xFFB388FF, 0xFF7C4DFF, 0xFF2962FF,
    0xFF40C4FF, 0xFF00E5FF, 0xFF00E676, 0xFFB8FF3C, 0xFFFFEB3B, 0xFFFFB300,
    0xFFFF6D00, 0xFFFFFFFF, 0xFF90A4AE, 0xFF000000
).map { it.toInt() }

/**
 * Seletor HSV com atalhos. [maxValue] limita o brilho (fundo do app fica escuro). A cor só vale
 * ao tocar em "Usar".
 */
@Composable
internal fun ColorPickerDialog(
    title: String,
    initial: Int,
    maxValue: Float,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit
) {
    val start = remember(initial) { ColorMath.toHsv(initial) }
    var hue by remember { mutableFloatStateOf(start[ColorMath.H]) }
    var sat by remember { mutableFloatStateOf(start[ColorMath.S]) }
    var value by remember { mutableFloatStateOf(start[ColorMath.V].coerceAtMost(maxValue)) }
    val argb = ColorMath.fromHsv(hue, sat, value)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonPalette.Panel,
        title = { Text(title, color = NeonPalette.TextHigh) },
        confirmButton = { TextButton(onClick = { onPick(argb) }) { Text("Usar", color = NeonPalette.Red) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = NeonPalette.TextMid) } },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .background(Color(argb), RoundedCornerShape(12.dp))
                            .border(1.dp, NeonPalette.GlassStroke, RoundedCornerShape(12.dp))
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(ColorMath.hex(argb), style = MonoLabel, color = NeonPalette.TextHigh)
                }
                Spacer(Modifier.height(12.dp))
                SwatchGrid(maxValue) { c ->
                    val hsv = ColorMath.toHsv(c)
                    hue = hsv[ColorMath.H]
                    sat = hsv[ColorMath.S]
                    value = hsv[ColorMath.V].coerceAtMost(maxValue)
                }
                Channel("Matiz", hue, 0f..HUE_MAX, hueTrack()) { hue = it }
                Channel(
                    "Saturação",
                    sat,
                    0f..1f,
                    listOf(Color(ColorMath.fromHsv(hue, 0f, value)), Color(ColorMath.fromHsv(hue, 1f, value)))
                ) { sat = it }
                Channel(
                    "Brilho",
                    value,
                    0f..maxValue,
                    listOf(Color.Black, Color(ColorMath.fromHsv(hue, sat, maxValue)))
                ) { value = it }
            }
        }
    )
}

@Composable
private fun SwatchGrid(maxValue: Float, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Swatches.chunked(Swatches.size / 2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { c ->
                    // No fundo, o atalho já aparece escurecido como vai ficar.
                    val shown = if (maxValue < 1f) ColorMath.darken(c) else c
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(shown))
                            .border(1.dp, NeonPalette.GlassStroke, CircleShape)
                            .clickable { onPick(shown) }
                    )
                }
            }
        }
    }
}

private fun hueTrack() = List(HUE_STEPS + 1) { Color(ColorMath.fromHsv(it * HUE_MAX / HUE_STEPS, 1f, 1f)) }

@Composable
private fun Channel(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    track: List<Color>,
    onChange: (Float) -> Unit
) {
    Column(Modifier.padding(top = 10.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = NeonPalette.TextMid)
        Box(contentAlignment = Alignment.Center) {
            // Faixa colorida atrás do slider: mostra o que cada posição dá.
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Brush.horizontalGradient(track))
            )
            Slider(
                value = value,
                onValueChange = onChange,
                valueRange = range,
                colors = SliderDefaults.colors(
                    thumbColor = NeonPalette.White,
                    activeTrackColor = Color.Transparent,
                    inactiveTrackColor = Color.Transparent
                )
            )
        }
    }
}
