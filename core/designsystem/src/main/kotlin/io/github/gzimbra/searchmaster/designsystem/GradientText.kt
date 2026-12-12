package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle

/** Texto pintado com o gradiente de marca. */
@Composable
fun GradientText(text: String, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current) {
    Text(text, modifier, style = style.copy(brush = Brush.linearGradient(NeonPalette.Accent)))
}
