package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.designsystem.AgoraMark
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass
import io.github.gzimbra.searchmaster.designsystem.pressScale
import io.github.gzimbra.searchmaster.designsystem.reduceMotion
import io.github.gzimbra.searchmaster.designsystem.springMotion
import kotlinx.coroutines.delay

/** Alterna destaque e brilho do tema entre os atalhos, como no layout original. */
private fun accentFor(index: Int): Color = if (index % 2 == 0) NeonPalette.Highlight else NeonPalette.Red

private const val COLUMNS = 4
private const val STAGGER_MS = 45L
private const val ENTRY_OFFSET_DP = 24f

/** Página inicial nativa (Compose) exibida sobre about:blank. [greet] = atalhos entram um a um. */
@Composable
internal fun HomePage(
    onOpen: (String) -> Unit,
    isPrivate: Boolean,
    quickLinks: QuickLinksStore,
    wallpaper: ImageBitmap?,
    greet: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .fillMaxSize()
            // Consome toques: nada atravessa para a GeckoView embaixo.
            .pointerInput(Unit) {}
    ) {
        HomeBackground(wallpaper, Modifier.fillMaxSize())
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp)
        ) {
            Spacer(Modifier.height(24.dp))
            // Só o símbolo, sem o nome escrito.
            AgoraMark(Modifier.size(176.dp))
            if (isPrivate) {
                Spacer(Modifier.height(6.dp))
                Text("ABA PRIVADA", style = MonoLabel, color = NeonPalette.White)
            }
            Spacer(Modifier.height(36.dp))
            QuickGrid(quickLinks, greet, onOpen)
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
private fun QuickGrid(store: QuickLinksStore, greet: Boolean, onOpen: (String) -> Unit) {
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
                            QuickTile("+", "Adicionar", NeonPalette.TextMid, index, greet, onClick = {
                                editing =
                                    Editing.New
                            })
                        } else {
                            QuickTile(
                                glyph = link.label.take(1).ifBlank { "•" },
                                label = link.label,
                                accent = accentFor(index),
                                index = index,
                                greet = greet,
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
    greet: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    val still = reduceMotion() || !greet
    var shown by remember { mutableStateOf(still) }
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
