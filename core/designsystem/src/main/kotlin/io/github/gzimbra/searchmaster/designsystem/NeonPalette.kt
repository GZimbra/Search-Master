package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * Paleta do app, derivada do [ThemeSpec] escolhido pelo usuário. [spec] é estado de snapshot:
 * quem lê uma cor em composição ou em drawWithCache é refeito sozinho quando o tema muda.
 * Texto e vidro são fixos (claros sobre fundo escuro), por legibilidade.
 */
object NeonPalette {
    /** Tema atual. Só [ThemeStore] troca. */
    var spec: ThemeSpec by mutableStateOf(ThemeSpec())
        internal set

    val Void: Color get() = Color(spec.background)
    val Deep: Color get() = lerp(Void, Color.White, 0.04f)
    val Panel: Color get() = lerp(Void, Color.White, 0.08f)
    val PanelHigh: Color get() = lerp(Void, Color.White, 0.12f)

    /** Cor de destaque (o "vermelho" do tema padrão). */
    val Red: Color get() = Color(spec.accent)

    /** Cor secundária. */
    val Crimson: Color get() = Color(spec.secondary)

    /** Meio-termo entre destaque e brilho, para gradientes. */
    val Ember: Color get() = lerp(Red, Highlight, 0.3f)

    /** Terceira cor dos gradientes (branco no tema padrão). */
    val Highlight: Color get() = Color(spec.highlight)

    val White = Color(0xFFFFFFFF)

    /** Conexão segura. */
    val Signal: Color get() = Highlight

    /** Conexão não segura. */
    val Warning = Color(0xFFFF8A80)

    val TextHigh = Color(0xFFF5F5F5)
    val TextMid = Color(0xFFB3B3B3)
    val TextLow = Color(0xFF7A7A7A)

    val GlassFillTop = Color(0x1FFFFFFF)
    val GlassFillBottom = Color(0x0AFFFFFF)
    val GlassStroke = Color(0x40FFFFFF)
    val GlassStrokeFaint = Color(0x0FFFFFFF)

    /** Gradiente de marca: destaque → meio-termo → brilho. */
    val Accent: List<Color> get() = listOf(Red, Ember, Highlight)

    /** Mesmo gradiente fechado em loop, para bordas giratórias sem emenda. */
    val AccentLoop: List<Color> get() = listOf(Red, Crimson, Highlight, Crimson, Red)

    /** Intensidade do brilho escolhida (aurora, halos). */
    val Glow: Float get() = spec.glow
}
