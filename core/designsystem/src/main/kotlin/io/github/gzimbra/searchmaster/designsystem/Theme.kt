package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun neonColors() = darkColorScheme(
    primary = NeonPalette.Red,
    onPrimary = NeonPalette.Void,
    secondary = NeonPalette.Crimson,
    onSecondary = NeonPalette.TextHigh,
    tertiary = NeonPalette.Ember,
    onTertiary = NeonPalette.Void,
    background = NeonPalette.Void,
    onBackground = NeonPalette.TextHigh,
    surface = NeonPalette.Deep,
    onSurface = NeonPalette.TextHigh,
    surfaceVariant = NeonPalette.Panel,
    onSurfaceVariant = NeonPalette.TextMid,
    surfaceContainerLowest = NeonPalette.Void,
    surfaceContainerLow = NeonPalette.Deep,
    surfaceContainer = NeonPalette.Panel,
    surfaceContainerHigh = NeonPalette.PanelHigh,
    surfaceContainerHighest = NeonPalette.PanelHigh,
    outline = NeonPalette.GlassStroke,
    outlineVariant = NeonPalette.GlassStrokeFaint,
    error = NeonPalette.Ember
)

private val base = Typography()

private val NeonTypography = base.copy(
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = base.labelSmall.copy(fontFamily = FontFamily.Monospace, letterSpacing = 1.5.sp)
)

/** Rótulos técnicos (status, contadores): monoespaçado, caixa alta. */
val MonoLabel = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 11.sp, letterSpacing = 2.sp)

/**
 * Tema escuro neon com as cores do [ThemeSpec] do usuário (sem cor dinâmica do sistema).
 * [reduceMotion] padrão = configuração do sistema (Escala de animação = 0 / Remover animações).
 */
@Composable
fun SearchMasterTheme(reduceMotion: Boolean = rememberSystemReduceMotion(), content: @Composable () -> Unit) {
    val spec = NeonPalette.spec
    val colors = remember(spec.accent, spec.secondary, spec.highlight, spec.background) { neonColors() }
    CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
        MaterialTheme(colorScheme = colors, typography = NeonTypography, content = content)
    }
}
