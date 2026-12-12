package io.github.gzimbra.searchmaster.feature.tabs

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass
import io.github.gzimbra.searchmaster.designsystem.neonBorder
import io.github.gzimbra.searchmaster.designsystem.pressScale
import io.github.gzimbra.searchmaster.designsystem.rememberLoopPhase
import io.github.gzimbra.searchmaster.designsystem.tweenMotion

private val CardShape = RoundedCornerShape(22.dp)
private const val CARD_RATIO = 0.78f
private const val SELECTED_BORDER_PERIOD_MS = 3_000
private const val SCANLINE_STEP_DP = 6f
private val Scanline = Color(0x0AFFFFFF)

@Composable
internal fun TabCard(
    tab: Tab,
    selected: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by tab.session.state.collectAsStateWithLifecycle()
    val interaction = remember { MutableInteractionSource() }
    val accent = if (tab.isPrivate) NeonPalette.Magenta else NeonPalette.Cyan
    val phase by rememberLoopPhase(SELECTED_BORDER_PERIOD_MS, "tab-border", enabled = selected)
    val borderAlpha by animateFloatAsState(if (selected) 1f else 0f, tweenMotion(Motion.MEDIUM), label = "sel")
    val home = UrlDisplay.isHome(state.url)

    Column(
        modifier = modifier
            .aspectRatio(CARD_RATIO)
            .pressScale(interaction, pressedScale = 0.95f)
            .glass(CardShape)
            .neonBorder(CardShape, width = 2.dp, phase = { phase }, alpha = { borderAlpha })
            .clip(CardShape)
            .clickable(interaction, ripple(color = accent), role = Role.Button, onClick = onSelect)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, top = 4.dp)) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(22.dp).background(accent.copy(alpha = 0.18f), CircleShape)
            ) {
                Text(UrlDisplay.monogram(state.url), color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                if (home) "Início" else UrlDisplay.host(state.url),
                style = MaterialTheme.typography.labelLarge,
                color = NeonPalette.TextHigh,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            NeonIconButton(
                NeonIcons.Close,
                "Fechar aba",
                onClose,
                tint = NeonPalette.TextMid,
                size = 40.dp,
                iconSize = 16.dp
            )
        }
        Preview(monogram = UrlDisplay.monogram(state.url), accent = accent, modifier = Modifier.weight(1f))
        Text(
            state.title.ifBlank { if (home) "Nova aba" else UrlDisplay.host(state.url) },
            style = MaterialTheme.typography.bodySmall,
            color = NeonPalette.TextMid,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(12.dp)
        )
        if (tab.isPrivate) {
            Text(
                "PRIVADA",
                style = MonoLabel,
                color = NeonPalette.Magenta,
                modifier = Modifier.padding(start = 12.dp, bottom = 10.dp)
            )
        }
    }
}

/** "Holograma" da aba: monograma grande sobre gradiente com scanlines. Sem captura de pixels da página. */
@Composable
private fun Preview(monogram: String, accent: Color, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                Brush.linearGradient(listOf(accent.copy(alpha = 0.22f), NeonPalette.Violet.copy(alpha = 0.10f)))
            )
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val step = SCANLINE_STEP_DP * density
            var y = 0f
            while (y < size.height) {
                drawLine(Scanline, Offset(0f, y), Offset(size.width, y))
                y += step
            }
        }
        Text(monogram, color = accent, fontSize = 44.sp, fontWeight = FontWeight.Black)
    }
}
