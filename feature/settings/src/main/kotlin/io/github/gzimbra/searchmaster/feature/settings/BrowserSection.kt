package io.github.gzimbra.searchmaster.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.common.BrowserPrefs
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette

/** Navegador padrão, abertura de arquivos e barra de favoritos. */
@Composable
internal fun BrowserSection(prefs: BrowserPrefs, onMakeDefaultBrowser: () -> Unit) {
    val showBar by prefs.showBookmarksBar.collectAsStateWithLifecycle()
    Section("NAVEGADOR") {
        Column {
            ActionItem(
                icon = NeonIcons.Globe,
                label = "Definir como navegador padrão",
                detail = "Links de outros apps abrem aqui",
                onClick = onMakeDefaultBrowser
            )
            ActionItem(
                icon = NeonIcons.Document,
                label = "PDF e HTML do aparelho",
                detail = "Ao abrir um arquivo, escolha Search Master e toque em \"Sempre\""
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(showBar, role = Role.Switch, onValueChange = prefs::setShowBookmarksBar)
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Icon(NeonIcons.Star, null, tint = NeonPalette.Red, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text("Barra de favoritos", style = MaterialTheme.typography.bodyLarge, color = NeonPalette.TextHigh)
                    Text(
                        "Atalhos fixos abaixo da barra de endereço",
                        style = MaterialTheme.typography.bodySmall,
                        color = NeonPalette.TextMid
                    )
                }
                Switch(
                    checked = showBar,
                    onCheckedChange = null,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = NeonPalette.Red,
                        checkedThumbColor = NeonPalette.White
                    )
                )
            }
        }
    }
}
