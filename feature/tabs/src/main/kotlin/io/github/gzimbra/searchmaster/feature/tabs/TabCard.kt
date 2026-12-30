package io.github.gzimbra.searchmaster.feature.tabs

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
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
import io.github.gzimbra.searchmaster.designsystem.rememberBorderPhase
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.chromeSnapshot
import io.github.gzimbra.searchmaster.engine.chromeState

private val CardShape = RoundedCornerShape(22.dp)
private const val CARD_RATIO = 0.78f
private const val SELECTED_BORDER_PERIOD_MS = 3_000
private const val SCANLINE_STEP_DP = 6f
private val Scanline = Color(0x0AFFFFFF)
private const val REVEAL_SCALE_FROM = 0.86f

/** Canto da miniatura; a página em voo termina com o mesmo raio. */
internal val PreviewCorner = 14.dp

/**
 * [airborne] = a página desta aba está em voo: a miniatura some (a foto está por cima) e o card fica
 * no tamanho final, onde ela vai pousar.
 */
@Composable
internal fun TabCard(
    tab: Tab,
    thumbnail: ImageBitmap?,
    selected: Boolean,
    reveal: () -> Float,
    airborne: () -> Boolean,
    onPreviewPositioned: (LayoutCoordinates) -> Unit,
    onSelect: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val chrome = remember(tab.session) { tab.session.chromeState() }
    val state by chrome.collectAsStateWithLifecycle(tab.session.chromeSnapshot())
    val interaction = remember { MutableInteractionSource() }
    val accent = if (tab.isPrivate) NeonPalette.White else NeonPalette.Red
    val phase by rememberBorderPhase(SELECTED_BORDER_PERIOD_MS, "tab-border", enabled = selected)
    val borderAlpha by animateFloatAsState(if (selected) 1f else 0f, tweenMotion(Motion.MEDIUM), label = "sel")
    val home = UrlDisplay.isHome(state.url)

    Column(
        modifier = modifier
            .aspectRatio(CARD_RATIO)
            .revealTransform(reveal, airborne)
            .pressScale(interaction, pressedScale = 0.95f)
            .glass(CardShape)
            .neonBorder(CardShape, width = 2.dp, phase = { phase }, alpha = { borderAlpha })
            .clip(CardShape)
            .clickable(interaction, ripple(color = accent), role = Role.Button, onClick = onSelect)
    ) {
        CardHeader(url = state.url, home = home, accent = accent, onClose = onClose)
        Preview(
            thumbnail = thumbnail,
            monogram = UrlDisplay.monogram(state.url),
            accent = accent,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp)
                .onPlaced(onPreviewPositioned)
                .graphicsLayer { alpha = if (airborne()) 0f else 1f }
        )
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
                color = NeonPalette.White,
                modifier = Modifier.padding(start = 12.dp, bottom = 10.dp)
            )
        }
    }
}

@Composable
private fun CardHeader(url: String, home: Boolean, accent: Color, onClose: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 12.dp, top = 4.dp)) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(22.dp).background(accent.copy(alpha = 0.18f), CircleShape)
        ) {
            Text(UrlDisplay.monogram(url), color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            if (home) "Início" else UrlDisplay.host(url),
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
}

/** Só transformações na fase de desenho: sem relayout nem recomposição por quadro. */
private fun Modifier.revealTransform(progress: () -> Float, airborne: () -> Boolean): Modifier = graphicsLayer {
    val p = progress()
    alpha = p.coerceIn(0f, 1f)
    val s = if (airborne()) 1f else REVEAL_SCALE_FROM + (1f - REVEAL_SCALE_FROM) * p
    scaleX = s
    scaleY = s
}

/** Miniatura da página; sem ela (aba ainda não fotografada) mostra o "holograma". */
@Composable
private fun Preview(thumbnail: ImageBitmap?, monogram: String, accent: Color, modifier: Modifier = Modifier) {
    Crossfade(
        // Só anima ganhar a primeira foto: trocar uma foto pela seguinte é direto, sem piscar.
        targetState = thumbnail != null,
        animationSpec = tweenMotion(Motion.MEDIUM),
        label = "thumb",
        modifier = modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(PreviewCorner))
    ) { hasImage ->
        if (hasImage && thumbnail != null) {
            Image(
                bitmap = thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize().background(NeonPalette.White)
            )
        } else {
            Hologram(monogram, accent)
        }
    }
}

/** "Holograma" da aba: monograma grande sobre gradiente com scanlines. */
@Composable
private fun Hologram(monogram: String, accent: Color) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(listOf(accent.copy(alpha = 0.22f), NeonPalette.Crimson.copy(alpha = 0.10f)))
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
