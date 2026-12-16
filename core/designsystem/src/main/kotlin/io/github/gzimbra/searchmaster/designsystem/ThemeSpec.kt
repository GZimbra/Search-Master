package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.runtime.Immutable

/** Como as transições se movem. Combina com qualquer paleta. */
enum class MotionStyle(val label: String, val detail: String) {
    Smooth("Suave", "Curvas macias, sem quique"),
    Bouncy("Elástico", "Molas com quique, mais vivo"),
    Snappy("Rápido", "Curto e direto"),
    Minimal("Mínimo", "Só esmaecer; fundos parados"),
    Off("Desligado", "Sem animação")
}

/** Fundo das telas (página inicial sem imagem, abas, configurações). */
enum class BackdropStyle(val label: String) {
    Aurora("Aurora + grade"),
    Glow("Só aurora"),
    Grid("Só grade"),
    Plain("Liso")
}

/**
 * Tema escolhido pelo usuário: cada parte muda sozinha e tudo combina livremente. Cores em ARGB.
 * Fundo sempre escuro (o seletor limita o brilho): o texto claro continua legível.
 */
@Immutable
data class ThemeSpec(
    val accent: Int = DEFAULT_ACCENT,
    val secondary: Int = DEFAULT_SECONDARY,
    val highlight: Int = DEFAULT_HIGHLIGHT,
    val background: Int = DEFAULT_BACKGROUND,
    val motion: MotionStyle = MotionStyle.Smooth,
    /** Multiplicador de velocidade das animações: 0.5 = metade, 2 = o dobro. */
    val speed: Float = 1f,
    val backdrop: BackdropStyle = BackdropStyle.Aurora,
    /** Intensidade do brilho (aurora, halo): 0..1.5. */
    val glow: Float = 1f,
    /** Bordas neon girando (barra de endereço, aba selecionada). */
    val animatedBorders: Boolean = true
) {
    fun withColors(preset: ThemePreset) = copy(
        accent = preset.accent,
        secondary = preset.secondary,
        highlight = preset.highlight,
        background = preset.background
    )

    companion object {
        const val DEFAULT_ACCENT = 0xFFFF1E2D.toInt()
        const val DEFAULT_SECONDARY = 0xFFC8102E.toInt()
        const val DEFAULT_HIGHLIGHT = 0xFFFFFFFF.toInt()
        const val DEFAULT_BACKGROUND = 0xFF000000.toInt()
        const val MIN_SPEED = 0.5f
        const val MAX_SPEED = 2f
        const val MAX_GLOW = 1.5f
    }
}

/** Ponto de partida de cores; depois cada cor pode ser trocada à parte. */
@Immutable
class ThemePreset(val name: String, val accent: Int, val secondary: Int, val highlight: Int, val background: Int) {
    companion object {
        val All = listOf(
            ThemePreset("Vermelho", 0xFFFF1E2D.toInt(), 0xFFC8102E.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt()),
            ThemePreset("Neon", 0xFF00E5FF.toInt(), 0xFFFF2BD6.toInt(), 0xFFB8FF3C.toInt(), 0xFF05010D.toInt()),
            ThemePreset("Esmeralda", 0xFF00E676.toInt(), 0xFF00897B.toInt(), 0xFFE0FFF0.toInt(), 0xFF010B07.toInt()),
            ThemePreset("Âmbar", 0xFFFFB300.toInt(), 0xFFFF6D00.toInt(), 0xFFFFF3D6.toInt(), 0xFF0D0802.toInt()),
            ThemePreset("Violeta", 0xFFB388FF.toInt(), 0xFF7C4DFF.toInt(), 0xFFFF80AB.toInt(), 0xFF07040F.toInt()),
            ThemePreset("Oceano", 0xFF40C4FF.toInt(), 0xFF2962FF.toInt(), 0xFFE1F5FE.toInt(), 0xFF020812.toInt()),
            ThemePreset("Gelo", 0xFFECEFF1.toInt(), 0xFF90A4AE.toInt(), 0xFFFFFFFF.toInt(), 0xFF0A0C0E.toInt()),
            ThemePreset("Pôr do sol", 0xFFFF4081.toInt(), 0xFFFF9100.toInt(), 0xFFFFEB3B.toInt(), 0xFF0E0308.toInt())
        )
    }
}
