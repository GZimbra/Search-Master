package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.ui.graphics.Color

/** Paleta neon sobre fundo "void". Todo contraste de texto ≥ 4.5:1 sobre [Void] e [Panel]. */
object NeonPalette {
    val Void = Color(0xFF05070D)
    val Deep = Color(0xFF0A0F1C)
    val Panel = Color(0xFF111A2E)
    val PanelHigh = Color(0xFF18233B)

    val Cyan = Color(0xFF22E4FF)
    val Violet = Color(0xFF8B5CF6)
    val Magenta = Color(0xFFFF3DCB)
    val Lime = Color(0xFF7CFFB2)
    val Amber = Color(0xFFFFB547)

    val TextHigh = Color(0xFFE8F0FF)
    val TextMid = Color(0xFF9AA8C7)
    val TextLow = Color(0xFF66739A)

    val GlassFillTop = Color(0x1FFFFFFF)
    val GlassFillBottom = Color(0x0AFFFFFF)
    val GlassStroke = Color(0x40FFFFFF)
    val GlassStrokeFaint = Color(0x0FFFFFFF)

    /** Gradiente de marca: ciano → violeta → magenta. */
    val Accent = listOf(Cyan, Violet, Magenta)

    /** Mesmo gradiente fechado em loop, para bordas giratórias sem emenda. */
    val AccentLoop = listOf(Cyan, Violet, Magenta, Violet, Cyan)
}
