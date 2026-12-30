package io.github.gzimbra.searchmaster.feature.tabs

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.designsystem.AuroraBackground
import io.github.gzimbra.searchmaster.designsystem.GradientText
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass
import io.github.gzimbra.searchmaster.designsystem.pressScale
import io.github.gzimbra.searchmaster.designsystem.springMotion
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import kotlin.math.abs

private val PillShape = RoundedCornerShape(percent = 50)
private val BAR_OFFSET = 40.dp

/** O fundo fecha antes da página pousar: a troca acontece escondida atrás do movimento. */
private const val BACKDROP_SPAN = 0.7f
private const val ANCHOR_NEW = "botao:nova"
private const val ANCHOR_NEW_PRIVATE = "botao:privada"

/** Grade de abas. Tudo se move pelo progresso de [transition]; itens se reordenam com animateItem. */
@Composable
internal fun TabsScreen(
    tabManager: TabManager,
    transition: TabTransition,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
    onNewTab: (private: Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    // Fechando, a grade ainda está na tela mas já não responde.
    val whenOpen: (() -> Unit) -> Unit = { action -> if (!transition.closing) action() }
    BackHandler(enabled = !transition.closing, onBack = onDismiss)
    val state by tabManager.state.collectAsStateWithLifecycle()

    Box(modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (transition.reveal.value / BACKDROP_SPAN).coerceIn(0f, 1f) }
                .background(NeonPalette.Void)
        ) { AuroraBackground(Modifier.fillMaxSize()) }
        Column(Modifier.fillMaxSize()) {
            Header(
                count = state.tabs.size,
                onDismiss = { whenOpen(onDismiss) },
                modifier = Modifier.barTransform(transition, fromTop = true)
            )
            TabGrid(
                state = state,
                tabManager = tabManager,
                transition = transition,
                onSelect = { id -> whenOpen { onSelect(id) } },
                onClose = { id -> whenOpen { onClose(id) } },
                modifier = Modifier.weight(1f).fillMaxWidth()
            )
            Actions(
                onNewTab = { private ->
                    whenOpen {
                        if (private) {
                            transition.anchors.launchFrom(ANCHOR_NEW_PRIVATE, NeonPalette.TextMid)
                        } else {
                            transition.anchors.launchFrom(ANCHOR_NEW, NeonPalette.Red)
                        }
                        onNewTab(private)
                    }
                },
                onPositioned = { key, at -> transition.anchors[key] = at },
                modifier = Modifier.barTransform(transition, fromTop = false)
            )
        }
    }
}

@Composable
private fun TabGrid(
    state: TabsState,
    tabManager: TabManager,
    transition: TabTransition,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val thumbnails by tabManager.thumbnails.collectAsStateWithLifecycle()
    val selectedIndex = state.tabs.indexOfFirst { it.id == state.selectedId }.coerceAtLeast(0)
    val itemFade = tweenMotion<Float>(Motion.FAST)
    val itemMove = springMotion(visibilityThreshold = IntOffset.VisibilityThreshold)
    LazyVerticalGrid(
        state = rememberLazyGridState(initialFirstVisibleItemIndex = selectedIndex),
        columns = GridCells.Adaptive(minSize = 156.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
    ) {
        itemsIndexed(state.tabs, key = { _, tab -> tab.id }) { index, tab ->
            DisposableEffect(tab.id) { onDispose { transition.anchors.forget(tab.id) } }
            TabCard(
                tab = tab,
                thumbnail = thumbnails[tab.id],
                selected = tab.id == state.selectedId,
                reveal = { cardReveal(transition.reveal.value, abs(index - selectedIndex)) },
                airborne = { transition.hero?.id == tab.id },
                onPreviewPositioned = { transition.anchors[tab.id] = it },
                onSelect = { onSelect(tab.id) },
                onClose = { onClose(tab.id) },
                modifier = Modifier.animateItem(
                    fadeInSpec = itemFade,
                    placementSpec = itemMove,
                    fadeOutSpec = itemFade
                )
            )
        }
    }
}

/** Cabeçalho desce e ações sobem junto com a grade. */
private fun Modifier.barTransform(transition: TabTransition, fromTop: Boolean): Modifier = graphicsLayer {
    val p = transition.reveal.value
    alpha = p.coerceIn(0f, 1f)
    translationY = (1f - p) * BAR_OFFSET.toPx() * (if (fromTop) -1f else 1f)
}

@Composable
private fun Header(count: Int, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp)
    ) {
        NeonIconButton(NeonIcons.Back, "Voltar ao navegador", onDismiss)
        Spacer(Modifier.width(4.dp))
        GradientText("Abas", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.weight(1f))
        Text(
            "$count ${if (count == 1) "ATIVA" else "ATIVAS"}",
            style = MonoLabel,
            color = NeonPalette.TextMid
        )
    }
}

@Composable
private fun Actions(
    onNewTab: (Boolean) -> Unit,
    onPositioned: (String, LayoutCoordinates) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxWidth().padding(16.dp)
    ) {
        ActionPill(
            label = "Nova aba",
            icon = NeonIcons.Add,
            filled = true,
            onClick = { onNewTab(false) },
            modifier = Modifier.weight(1f).onPlaced { onPositioned(ANCHOR_NEW, it) }
        )
        ActionPill(
            label = "Privada",
            icon = NeonIcons.Shield,
            filled = false,
            onClick = { onNewTab(true) },
            modifier = Modifier.weight(1f).onPlaced { onPositioned(ANCHOR_NEW_PRIVATE, it) }
        )
    }
}

@Composable
private fun ActionPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interaction = remember { MutableInteractionSource() }
    val content = if (filled) NeonPalette.Void else NeonPalette.White
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = modifier
            .height(52.dp)
            .pressScale(interaction, pressedScale = 0.95f)
            .clip(PillShape)
            .then(
                if (filled) {
                    Modifier.background(Brush.horizontalGradient(NeonPalette.Accent), PillShape)
                } else {
                    Modifier.glass(PillShape).background(NeonPalette.White.copy(alpha = 0.08f), PillShape)
                }
            )
            .clickable(interaction, ripple(color = Color.White), role = Role.Button, onClick = onClick)
    ) {
        Icon(icon, null, tint = content, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = content, style = MaterialTheme.typography.titleMedium)
    }
}
