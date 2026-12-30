package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import kotlin.math.PI
import kotlin.math.sin

/**
 * Símbolo da Ágora com movimento ligado ao que o navegador faz: pacotes entram pelas três hastes do
 * nó de rede, o núcleo pulsa ao recebê-los, a onda acende o escudo e um radar varre o globo.
 * Na entrada, as partes do escudo se fecham em volta da letra.
 *
 * Parado (sistema ou estilo "Mínimo"/"Desligado"), mostra o símbolo inteiro sem agendar quadros.
 */
@Composable
fun AgoraMark(modifier: Modifier = Modifier) {
    val still = reduceMotion() || NeonPalette.spec.motion == MotionStyle.Minimal
    val phase = rememberLoopPhase(MARK_PERIOD_MS, "agora-mark")
    val entry = remember { Animatable(if (still) 1f else 0f) }
    val entrySpec = springMotion<Float>()
    LaunchedEffect(Unit) { entry.animateTo(1f, entrySpec) }
    val paths = remember { MarkPaths() }

    Spacer(
        modifier.drawWithCache {
            // Cores lidas aqui: acompanham a troca de tema. Por quadro só mudam posição e opacidade.
            val colors = MarkColors()
            val unit = size.minDimension / BOX
            onDrawBehind {
                val cycle = if (still) 0f else (phase.value * CYCLES) % 1f
                translate((size.width - size.minDimension) / 2f, (size.height - size.minDimension) / 2f) {
                    scale(unit, unit, Offset.Zero) {
                        drawGlow(colors, cycle)
                        drawShield(paths, colors, entry.value, cycle)
                        drawPath(paths.letter, colors.main, alpha = entry.value.coerceIn(0f, 1f))
                        drawPath(paths.globe, colors.ink, alpha = entry.value.coerceIn(0f, 1f))
                        if (!still) drawRadar(paths, colors, phase.value * FULL_TURN)
                        drawPath(paths.hub, colors.ink)
                        if (!still) drawPackets(colors, cycle)
                        val swell = CORE_SWELL * pulse(cycle, CORE_FROM, CORE_TO)
                        drawCircle(colors.main, CORE_RADIUS * (1f + swell), Center)
                    }
                }
            }
        }
    )
}

private class MarkPaths {
    val shieldLeft = parse(SHIELD_LEFT)
    val shieldRight = parse(SHIELD_RIGHT)
    val shieldBottom = parse(SHIELD_BOTTOM)
    val letter = parse(LETTER)
    val globe = parse(GLOBE)
    val hub = parse(HUB)

    private fun parse(data: String): Path = PathParser().parsePathString(data).toPath()
}

private class MarkColors {
    val main = NeonPalette.Red
    val lit = NeonPalette.Ember
    val ink = NeonPalette.White
    val glow = Brush.radialGradient(
        listOf(main.copy(alpha = (GLOW_ALPHA * NeonPalette.Glow).coerceIn(0f, 1f)), Color.Transparent),
        Center,
        GLOW_RADIUS
    )

    // Cauda do radar: transparente até perto do fim da volta e cheia na ponta.
    val radar = Brush.sweepGradient(
        0f to Color.Transparent,
        RADAR_TAIL to Color.Transparent,
        1f to main,
        center = Center
    )
}

private fun DrawScope.drawGlow(colors: MarkColors, cycle: Float) {
    val alpha = GLOW_REST + (1f - GLOW_REST) * pulse(cycle, CORE_FROM, WAVE_TO)
    drawCircle(colors.glow, GLOW_RADIUS, Center, alpha = alpha)
}

private fun DrawScope.drawShield(paths: MarkPaths, colors: MarkColors, entry: Float, cycle: Float) {
    val open = (1f - entry) * SHIELD_OPEN
    val alpha = entry.coerceIn(0f, 1f)
    val light = pulse(cycle, WAVE_FROM, WAVE_TO)
    fun part(path: Path, dx: Float, dy: Float) = translate(dx, dy) {
        drawPath(path, colors.main, alpha = alpha)
        if (light > 0f) {
            drawPath(path, colors.lit, alpha = alpha * light)
            drawPath(path, colors.lit, alpha = alpha * light * HALO_ALPHA, style = HaloStroke)
        }
    }
    part(paths.shieldLeft, -open, 0f)
    part(paths.shieldRight, open, 0f)
    part(paths.shieldBottom, 0f, open)
}

private fun DrawScope.drawRadar(paths: MarkPaths, colors: MarkColors, degrees: Float) {
    clipPath(paths.globe) {
        rotate(degrees, Center) { drawCircle(colors.radar, BOX / 2f, Center) }
    }
}

/** Um pacote por haste, da ponta até o anel do nó. */
private fun DrawScope.drawPackets(colors: MarkColors, cycle: Float) {
    if (cycle >= CORE_FROM) return
    val t = cycle / CORE_FROM
    val distance = SPOKE_TIP + (SPOKE_BASE - SPOKE_TIP) * t * t
    val alpha = pulse(t, 0f, 1f).coerceAtMost(PACKET_FULL) / PACKET_FULL
    for (degrees in SpokeAngles) {
        rotate(degrees, Center) {
            drawCircle(colors.main, PACKET_RADIUS, Offset(Center.x + distance, Center.y), alpha = alpha)
        }
    }
}

/** Sobe de 0 a 1 e volta a 0 entre [from] e [to]; fora disso é 0. */
private fun pulse(t: Float, from: Float, to: Float): Float =
    if (t <= from || t >= to) 0f else sin((t - from) / (to - from) * PI.toFloat())

private const val MARK_PERIOD_MS = 6_000
private const val CYCLES = 2f
private const val FULL_TURN = 360f

/** O desenho usa uma caixa de 100 x 100 com o nó no centro. */
private const val BOX = 100f
private val Center = Offset(BOX / 2f, BOX / 2f)

private const val CORE_RADIUS = 3.26f
private const val CORE_SWELL = 0.55f
private const val CORE_FROM = 0.42f
private const val CORE_TO = 0.66f
private const val WAVE_FROM = 0.5f
private const val WAVE_TO = 0.96f

private const val GLOW_RADIUS = 50f
private const val GLOW_ALPHA = 0.42f
private const val GLOW_REST = 0.45f
private const val HALO_ALPHA = 0.35f
private val HaloStroke = Stroke(width = 1.6f)
private const val SHIELD_OPEN = 14f
private const val RADAR_TAIL = 0.72f

private const val SPOKE_TIP = 17.2f
private const val SPOKE_BASE = 8.8f
private const val PACKET_RADIUS = 1.25f
private const val PACKET_FULL = 0.5f
private val SpokeAngles = floatArrayOf(180f, -45f, 90f)

private const val SHIELD_LEFT =
    "M36.11,8.82L33.45,14.98L10.39,24.15C9.66,38.04 11.35,47.71 14.73,57.61L12.08,63.65" +
        "C6.64,51.33 4.83,36.84 5.80,20.89Z"

private const val SHIELD_RIGHT =
    "M63.89,8.82L66.55,14.98L89.61,24.15C90.34,38.04 88.65,47.71 85.27,57.61L87.92,63.65" +
        "C93.36,51.33 95.17,36.84 94.20,20.89Z"

private const val SHIELD_BOTTOM =
    "M29.35,80.80C35.39,86.59 42.63,91.55 50.00,94.93C57.37,91.55 64.61,86.59 70.65,80.80L72.71,85.27" +
        "C66.43,91.30 58.57,96.50 50.00,100.12C41.43,96.50 33.57,91.30 27.29,85.27Z"

private const val LETTER =
    "M35.14,16.67L42.39,0.12L57.73,0.12L74.15,38.16A26.33,26.33 0 0 1 75.97,53.38L54.71,4.95L45.29,4.95" +
        "L41.18,14.61A35.39,35.39 0 0 0 35.14,16.67ZM35.87,26.81L11.96,81.04L21.62,81.04L30.43,60.87" +
        "L42.15,60.87A13.41,13.41 0 0 0 45.29,62.56L45.29,65.58L33.45,65.58L24.64,85.75L4.83,85.75" +
        "L25.85,38.16A26.33,26.33 0 0 1 35.87,26.81ZM54.71,62.56A13.41,13.41 0 0 0 57.85,60.87L69.57,60.87" +
        "L78.38,81.04L88.04,81.04L81.16,65.46A35.39,35.39 0 0 0 83.82,59.66L95.29,85.75L75.36,85.75" +
        "L66.55,65.58L54.71,65.58ZM50.00,16.43L58.21,34.90L55.56,37.68A13.41,13.41 0 0 0 54.11,37.08" +
        "L50.00,28.14L45.89,37.08A13.41,13.41 0 0 0 37.92,43.84ZM62.92,46.01L67.03,55.19L62.44,55.19" +
        "A13.41,13.41 0 0 0 62.92,46.01Z"

private const val GLOBE =
    "M47.83,15.70L45.77,20.65A28.38,28.38 0 0 0 24.03,37.44L17.03,52.42A33.21,33.21 0 0 1 47.83,15.70Z" +
        "M52.17,15.70A33.21,33.21 0 0 1 57.25,16.43L59.66,21.98A28.38,28.38 0 0 0 54.23,20.65ZM69.69,22.10" +
        "A33.21,33.21 0 0 1 75.72,69.69L73.55,64.61A28.38,28.38 0 0 0 75.97,37.44ZM23.67,59.78" +
        "A28.38,28.38 0 0 0 26.33,64.61L24.28,69.69A33.21,33.21 0 0 1 21.26,65.22ZM33.33,71.62" +
        "A28.38,28.38 0 0 0 66.79,71.62L68.72,76.09A33.21,33.21 0 0 1 31.28,76.09Z"

private const val HUB =
    "M39.14,52.36L30.92,52.36L30.92,47.64L39.14,47.64A11.11,11.11 0 0 1 56.01,40.66L61.83,34.84" +
        "L65.16,38.17L59.34,43.99A11.11,11.11 0 0 1 52.36,60.86L52.36,69.08L47.64,69.08L47.64,60.86" +
        "A11.11,11.11 0 0 1 39.14,52.36ZM56.40,50.00A6.40,6.40 0 1 0 43.60,50.00A6.40,6.40 0 1 0 56.40,50.00Z"

