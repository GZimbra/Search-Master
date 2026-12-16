package io.github.gzimbra.searchmaster.feature.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.common.HomeWallpaperStore
import io.github.gzimbra.searchmaster.designsystem.LocalHomeWallpaperStore
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import kotlinx.coroutines.launch

/** Fundo da página inicial: escolher uma foto do aparelho (seletor do sistema, sem permissão) ou voltar ao padrão. */
@Composable
internal fun WallpaperSection() {
    val store = LocalHomeWallpaperStore.current ?: return
    Section("PÁGINA INICIAL") { WallpaperControls(store) }
}

@Composable
private fun WallpaperControls(store: HomeWallpaperStore) {
    val wallpaper by store.wallpaper.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            status = "Importando…"
            scope.launch {
                status = store.import(uri).fold({ null }, { "Não foi possível usar esta imagem" })
            }
        }
    }
    Column {
        Action(
            icon = NeonIcons.Image,
            label = if (wallpaper == null) "Escolher imagem de fundo" else "Trocar imagem de fundo",
            detail = status ?: if (wallpaper == null) "Padrão" else "Imagem do aparelho",
            onClick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        )
        if (wallpaper != null) {
            Action(
                icon = NeonIcons.Close,
                label = "Remover imagem de fundo",
                detail = null,
                onClick = { scope.launch { store.clear() } }
            )
        }
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, detail: String?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp)
    ) {
        Icon(icon, null, tint = NeonPalette.Red, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = NeonPalette.TextHigh)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = NeonPalette.TextMid)
        }
    }
}
