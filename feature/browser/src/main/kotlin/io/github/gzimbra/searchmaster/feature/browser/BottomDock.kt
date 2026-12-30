package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass
import io.github.gzimbra.searchmaster.designsystem.neonBorder
import io.github.gzimbra.searchmaster.designsystem.pressScale
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.EngineSessionState

private val DockShape = RoundedCornerShape(28.dp)
private const val MAX_TAB_BADGE = 99

/** Doca flutuante inferior: navegação ao alcance do polegar. */
@Composable
internal fun BottomDock(state: EngineSessionState, tabCount: Int, actions: DockActions, modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .height(60.dp)
            .glass(DockShape)
    ) {
        NeonIconButton(NeonIcons.Back, "Voltar", actions.onBack, enabled = state.canGoBack)
        NeonIconButton(NeonIcons.Forward, "Avançar", actions.onForward, enabled = state.canGoForward)
        NeonIconButton(NeonIcons.Home, "Início", actions.onHome, tint = NeonPalette.Red)
        TabCounter(tabCount, actions.onTabs)
        DockMenu(actions)
    }
}

@Composable
private fun TabCounter(count: Int, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .pressScale(interaction)
            .clip(CircleShape)
            .clickable(interaction, ripple(color = NeonPalette.Red), role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Abas: $count" }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(24.dp).neonBorder(RoundedCornerShape(7.dp), width = 1.75.dp)
        ) {
            val slide = tweenMotion<IntOffset>(Motion.MEDIUM)
            val fade = tweenMotion<Float>(Motion.MEDIUM)
            AnimatedContent(
                targetState = count,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInVertically(slide) { it * dir } + fadeIn(fade)) togetherWith
                        (slideOutVertically(slide) { -it * dir } + fadeOut(fade))
                },
                label = "tab-count"
            ) { n ->
                Text(
                    if (n > MAX_TAB_BADGE) "∞" else n.toString(),
                    style = MonoLabel.copy(fontSize = 12.sp, letterSpacing = 0.sp, fontWeight = FontWeight.Bold),
                    color = NeonPalette.TextHigh
                )
            }
        }
    }
}

@Composable
private fun DockMenu(actions: DockActions) {
    var open by remember { mutableStateOf(false) }
    Box {
        NeonIconButton(NeonIcons.More, "Menu", { open = true })
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = RoundedCornerShape(20.dp),
            containerColor = NeonPalette.Panel
        ) {
            MenuItem("Nova aba", NeonIcons.Add) {
                open = false
                actions.onNewTab()
            }
            MenuItem("Nova aba privada", NeonIcons.Lock) {
                open = false
                actions.onNewPrivateTab()
            }
            actions.onToggleBookmark?.let { toggle ->
                MenuItem(
                    if (actions.bookmarked) "Remover dos favoritos" else "Adicionar aos favoritos",
                    if (actions.bookmarked) NeonIcons.Star else NeonIcons.StarOutline
                ) {
                    open = false
                    toggle()
                }
            }
            actions.onAddToHome?.let { add ->
                MenuItem("Adicionar à página inicial", NeonIcons.Home) {
                    open = false
                    add()
                }
            }
            MenuItem("Abrir arquivo (PDF, HTML…)", NeonIcons.Document) {
                open = false
                actions.onOpenFile()
            }
            MenuItem("Downloads", NeonIcons.Download) {
                open = false
                actions.onDownloads()
            }
            MenuItem("Favoritos e histórico", NeonIcons.History) {
                open = false
                actions.onLibrary()
            }
            MenuItem("Painel de segurança", NeonIcons.Shield) {
                open = false
                actions.onSecurityPanel()
            }
            MenuItem("Configurações", NeonIcons.Settings) {
                open = false
                actions.onSettings()
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = NeonPalette.TextHigh) },
        leadingIcon = { Icon(icon, null, tint = NeonPalette.Red, modifier = Modifier.size(20.dp)) },
        onClick = onClick
    )
}
