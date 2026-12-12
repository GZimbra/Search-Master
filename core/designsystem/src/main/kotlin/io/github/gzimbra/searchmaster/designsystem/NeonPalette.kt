package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.ui.graphics.Color

/** Paleta preto, vermelho e branco. Texto de corpo com contraste ≥ 4.5:1 sobre [Void] e [Panel]. */
object NeonPalette {
    val Void = Color(0xFF000000)
    val Deep = Color(0xFF0A0A0A)
    val Panel = Color(0xFF141414)
    val PanelHigh = Color(0xFF1F1F1F)

    /** Vermelho de marca. */
    val Red = Color(0xFFFF1E2D)
    val Crimson = Color(0xFFC8102E)
    val Ember = Color(0xFFFF5C4D)
    val White = Color(0xFFFFFFFF)

    /** Conexão segura: branco (sem verde, para manter a paleta de três cores). */
    val Signal = White

    /** Conexão não segura: vermelho claro. */
    val Warning = Color(0xFFFF8A80)

    val TextHigh = Color(0xFFF5F5F5)
    val TextMid = Color(0xFFB3B3B3)
    val TextLow = Color(0xFF7A7A7A)

    val GlassFillTop = Color(0x1FFFFFFF)
    val GlassFillBottom = Color(0x0AFFFFFF)
    val GlassStroke = Color(0x40FFFFFF)
    val GlassStrokeFaint = Color(0x0FFFFFFF)

    /** Gradiente de marca: vermelho → brasa → branco. */
    val Accent = listOf(Red, Ember, White)

    /** Mesmo gradiente fechado em loop, para bordas giratórias sem emenda. */
    val AccentLoop = listOf(Red, Crimson, White, Crimson, Red)
}
