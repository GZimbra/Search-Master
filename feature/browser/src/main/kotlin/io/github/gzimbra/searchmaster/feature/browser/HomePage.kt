package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.designsystem.AuroraBackground
import io.github.gzimbra.searchmaster.designsystem.GradientText
import io.github.gzimbra.searchmaster.designsystem.LocalReduceMotion
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass
import io.github.gzimbra.searchmaster.designsystem.motion
import io.github.gzimbra.searchmaster.designsystem.pressScale
import io.github.gzimbra.searchmaster.designsystem.reduceMotion
import io.github.gzimbra.searchmaster.designsystem.rememberLoopPhase
import io.github.gzimbra.searchmaster.designsystem.springMotion
import kotlinx.coroutines.delay

/** Alterna destaque e brilho do tema entre os atalhos, como no layout original. */
private fun accentFor(index: Int): Color = if (index % 2 == 0) NeonPalette.Highlight else NeonPalette.Red

private const val COLUMNS = 4
private const val STAGGER_MS = 45L
private const val REACTOR_PERIOD_MS = 9_000
private const val ENTRY_OFFSET_DP = 24f

/** Página inicial nativa (Compose) exibida sobre about:blank. */
@Composable
internal fun HomePage(
    onOpen: (String) -> Unit,
    isPrivate: Boolean,
    quickLinks: QuickLinksStore,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .fillMaxSize()
            // Consome toques: nada atravessa para a GeckoView embaixo.
            .pointerInput(Unit) {}
    ) {
        HomeBackground(Modifier.fillMaxSize())
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)
        ) {
            Spacer(Modifier.height(24.dp))
            Reactor(Modifier.size(132.dp))
            Spacer(Modifier.height(20.dp))
            GradientText(
                "SEARCH MASTER",
                style = MaterialTheme.typography.headlineMedium.copy(
                    letterSpacing = 6.sp,
                    fontWeight = FontWeight.Black
                )
            )
            if (isPrivate) {
                Spacer(Modifier.height(6.dp))
                Text("ABA PRIVADA", style = MonoLabel, color = NeonPalette.White)
            }
            Spacer(Modifier.height(36.dp))
            QuickGrid(quickLinks, onOpen)
        }
    }
}

/** Qual atalho o diálogo edita: índice existente ou novo. */
private sealed interface Editing {
    data object New : Editing

    data class Existing(val index: Int) : Editing
}

/**
 * Grade de atalhos editável: toque abre, toque longo edita (nome, endereço, posição, remover),
 * "+" adiciona. Células de largura fixa: a última linha não espalha os itens.
 */
@Composable
private fun QuickGrid(store: QuickLinksStore, onOpen: (String) -> Unit) {
    val links by store.links.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Editing?>(null) }
    val cells: List<QuickLink?> = if (links.size < QuickLinksStore.MAX_LINKS) links + null else links

    Column(verticalArrangement = Arrangement.spacedBy(18.dp), modifier = Modifier.fillMaxWidth()) {
        cells.chunked(COLUMNS).forEachIndexed { row, items ->
            Row(Modifier.fillMaxWidth()) {
                items.forEachIndexed { col, link ->
                    val index = row * COLUMNS + col
                    Box(contentAlignment = Alignment.TopCenter, modifier = Modifier.weight(1f)) {
                        if (link == null) {
                            QuickTile("+", "Adicionar", NeonPalette.TextMid, index, onClick = { editing = Editing.New })
                        } else {
                            QuickTile(
                                glyph = link.label.take(1).ifBlank { "•" },
                                label = link.label,
                                accent = accentFor(index),
                                index = index,
                                onClick = { onOpen(link.url) },
                                onLongClick = { editing = Editing.Existing(index) }
                            )
                        }
                    }
                }
                repeat(COLUMNS - items.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }

    when (val e = editing) {
        null -> Unit

        Editing.New -> QuickLinkDialog(
            initial = null,
            onSave = { label, url -> store.add(label, url) },
            onDismiss = { editing = null }
        )

        is Editing.Existing -> links.getOrNull(e.index)?.let { link ->
            QuickLinkDialog(
                initial = link,
                onSave = { label, url -> store.update(e.index, label, url) },
                onDismiss = { editing = null },
                onDelete = { store.remove(e.index) },
                onMoveBack = if (e.index > 0) ({ store.move(e.index, -1) }) else null,
                onMoveForward = if (e.index < links.lastIndex) ({ store.move(e.index, 1) }) else null,
                onReset = store::reset
            )
        }
    }
}

@Composable
private fun QuickTile(
    glyph: String,
    label: String,
    accent: Color,
    index: Int,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val reduce = reduceMotion()
    var shown by remember { mutableStateOf(reduce) }
    LaunchedEffect(Unit) {
        delay(STAGGER_MS * index)
        shown = true
    }
    val progress by animateFloatAsState(if (shown) 1f else 0f, springMotion(playful = true), label = "tile-in")
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(76.dp)
            .graphicsLayer {
                alpha = progress.coerceIn(0f, 1f)
                translationY = (1f - progress) * ENTRY_OFFSET_DP * density
            }
            .pressScale(interaction)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(color = accent),
                role = Role.Button,
                onLongClickLabel = if (onLongClick != null) "Editar atalho" else null,
                onLongClick = onLongClick,
                onClick = onClick
            )
            .padding(vertical = 6.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(56.dp)
                .glass(shape)
                .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.22f), Color.Transparent)), shape)
        ) {
            Text(glyph.uppercase(), color = accent, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = NeonPalette.TextMid,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** Anéis concêntricos girando em velocidades opostas em volta de um núcleo luminoso. */
@Composable
private fun Reactor(modifier: Modifier = Modifier) {
    // Sem limite de quadros: o limitador por tempo dava passos desiguais em telas de 90/120 Hz
    // (o logo "engasgava"). O loop sincronizado com a tela é liso e o desenho já está em cache.
    val phase = rememberLoopPhase(REACTOR_PERIOD_MS, "reactor")
    Spacer(
        modifier.drawWithCache {
            // Pincéis e traços montados uma vez por tamanho; por quadro só gira.
            val center = size.center
            val core = Brush.radialGradient(
                listOf(
                    NeonPalette.Red.copy(alpha = (CORE_ALPHA * NeonPalette.Glow).coerceAtMost(1f)),
                    Color.Transparent
                ),
                center,
                size.minDimension * 0.32f
            )
            val rings = Rings.map { RingCache(it, size.minDimension * it.radius, it.width.toPx(), center) }
            val hairline = Stroke(1f)
            onDrawBehind {
                val deg = phase.value * FULL_TURN
                drawCircle(core, radius = size.minDimension * 0.32f)
                rings.forEach { ring ->
                    rotate(deg * ring.spec.speed) {
                        drawArc(
                            brush = ring.brush,
                            startAngle = 0f,
                            sweepAngle = ring.spec.sweep,
                            useCenter = false,
                            topLeft = ring.topLeft,
                            size = ring.box,
                            style = ring.stroke
                        )
                        drawCircle(NeonPalette.GlassStrokeFaint, ring.radius, style = hairline)
                    }
                }
                drawCircle(NeonPalette.TextHigh, radius = size.minDimension * 0.06f)
            }
        }
    )
}

private const val FULL_TURN = 360f

private const val CORE_ALPHA = 0.55f

/** [colors] é lida ao montar o cache do desenho: acompanha a troca de tema. */
private class Ring(val radius: Float, val width: Dp, val speed: Float, val sweep: Float, val colors: () -> List<Color>)

private class RingCache(val spec: Ring, val radius: Float, widthPx: Float, center: Offset) {
    val brush = Brush.sweepGradient(spec.colors() + Color.Transparent, center)
    val topLeft = Offset(center.x - radius, center.y - radius)
    val box = Size(radius * 2, radius * 2)
    val stroke = Stroke(widthPx, cap = StrokeCap.Round)
}

private val Rings = listOf(
    Ring(radius = 0.46f, width = 3.dp, speed = 1f, sweep = 250f, colors = { NeonPalette.Accent }),
    Ring(
        radius = 0.36f,
        width = 2.dp,
        speed = -1.6f,
        sweep = 140f,
        colors = { listOf(NeonPalette.Ember, NeonPalette.Crimson) }
    ),
    Ring(
        radius = 0.26f,
        width = 1.5.dp,
        speed = 2.4f,
        sweep = 90f,
        colors = { listOf(NeonPalette.Signal, NeonPalette.Red) }
    )
)
