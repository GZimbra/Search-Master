package io.github.gzimbra.searchmaster.feature.tabs

import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.designsystem.AuroraBackground
import io.github.gzimbra.searchmaster.designsystem.GradientText
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass
import io.github.gzimbra.searchmaster.designsystem.pressScale

private val PillShape = RoundedCornerShape(percent = 50)

/** Grade de abas. Itens entram, saem e se reordenam animados (animateItem). */
@Composable
fun TabsScreen(
    tabManager: TabManager,
    onSelect: (String) -> Unit,
    onClose: (String) -> Unit,
    onNewTab: (private: Boolean) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onDismiss)
    val state by tabManager.state.collectAsStateWithLifecycle()
    val thumbnails by tabManager.thumbnails.collectAsStateWithLifecycle()

    Box(modifier.fillMaxSize().background(NeonPalette.Void)) {
        AuroraBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            Header(count = state.tabs.size, onDismiss = onDismiss)
            LazyVerticalGrid(
                state = rememberLazyGridState(
                    initialFirstVisibleItemIndex = state.tabs.indexOfFirst {
                        it.id == state.selectedId
                    }.coerceAtLeast(0)
                ),
                columns = GridCells.Adaptive(minSize = 156.dp),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                itemsIndexed(state.tabs, key = { _, tab -> tab.id }) { index, tab ->
                    TabCard(
                        tab = tab,
                        thumbnail = thumbnails[tab.id],
                        selected = tab.id == state.selectedId,
                        enterIndex = index,
                        onSelect = { onSelect(tab.id) },
                        onClose = { onClose(tab.id) },
                        modifier = Modifier.animateItem()
                    )
                }
            }
            Actions(onNewTab)
        }
    }
}

@Composable
private fun Header(count: Int, onDismiss: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp)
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
private fun Actions(onNewTab: (Boolean) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth().padding(16.dp)
    ) {
        ActionPill(
            label = "Nova aba",
            icon = NeonIcons.Add,
            filled = true,
            onClick = { onNewTab(false) },
            modifier = Modifier.weight(1f)
        )
        ActionPill(
            label = "Privada",
            icon = NeonIcons.Shield,
            filled = false,
            onClick = { onNewTab(true) },
            modifier = Modifier.weight(1f)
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
