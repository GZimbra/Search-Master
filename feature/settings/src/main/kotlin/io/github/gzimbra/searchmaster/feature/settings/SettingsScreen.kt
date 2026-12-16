package io.github.gzimbra.searchmaster.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import io.github.gzimbra.searchmaster.designsystem.AuroraBackground
import io.github.gzimbra.searchmaster.designsystem.GradientText
import io.github.gzimbra.searchmaster.designsystem.LocalReduceMotion
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass

private val CardShape = RoundedCornerShape(22.dp)

@Composable
fun SettingsScreen(
    versionName: String,
    deps: SettingsDeps,
    onOpenUrl: (String) -> Unit,
    onOpenLibrary: () -> Unit,
    onMakeDefaultBrowser: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    Box(modifier.fillMaxSize().background(NeonPalette.Void)) {
        AuroraBackground(Modifier.fillMaxSize())
        Column(
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
                NeonIconButton(NeonIcons.Back, "Voltar", onBack)
                Spacer(Modifier.width(4.dp))
                GradientText("Configurações", style = MaterialTheme.typography.headlineMedium)
            }
            ThemeSection(deps.theme)
            BrowserSection(deps.prefs, onMakeDefaultBrowser)
            GoogleAccountSection(deps.account, onOpenUrl)
            ImportSection(deps, onOpenLibrary)
            Section("BUSCA") {
                Item("Mecanismo padrão", "Google")
            }
            WallpaperSection()
            Section("SISTEMA") {
                Item("Versão", "Search Master $versionName")
                Item("Motor", "GeckoView")
            }
            Section("APARÊNCIA") {
                Item(
                    "Animações",
                    if (LocalReduceMotion.current) "Reduzidas (sistema)" else NeonPalette.spec.motion.label
                )
                Item("Páginas", "Preferem modo escuro")
            }
        }
    }
}

@Composable
internal fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Text(
            title,
            style = MonoLabel,
            color = NeonPalette.Red,
            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp)
        )
        Column(Modifier.fillMaxWidth().glass(CardShape).padding(vertical = 6.dp)) { content() }
    }
}

@Composable
private fun Item(label: String, value: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = NeonPalette.TextHigh,
            modifier = Modifier.weight(1f)
        )
        Text(value, style = MaterialTheme.typography.bodyMedium, color = NeonPalette.TextMid)
    }
}

@Composable
internal fun ActionItem(
    icon: ImageVector,
    label: String,
    detail: String?,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        Icon(icon, null, tint = NeonPalette.Red, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) NeonPalette.TextHigh else NeonPalette.TextLow
            )
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = NeonPalette.TextMid)
        }
    }
}
