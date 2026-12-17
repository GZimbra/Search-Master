package io.github.gzimbra.searchmaster

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.data.DownloadRepository
import io.github.gzimbra.searchmaster.data.DownloadStatus
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette

/** Espaço da doca inferior: o aviso fica logo acima dela. */
private val DOCK_CLEARANCE = 96.dp
private const val PERCENT = 100

/**
 * Aviso flutuante enquanto há download em andamento: nome, porcentagem e barra. Toque abre a
 * lista de downloads. Some sozinho quando tudo termina.
 */
@Composable
fun DownloadProgressChip(downloads: DownloadRepository, visible: Boolean, onClick: () -> Unit) {
    val items by downloads.items.collectAsStateWithLifecycle(emptyList())
    val running = items.filter { it.status == DownloadStatus.Running }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        AnimatedVisibility(
            visible = visible && running.isNotEmpty(),
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = DOCK_CLEARANCE)
        ) {
            val first = running.firstOrNull() ?: return@AnimatedVisibility
            val fraction = first.fraction
            val title = if (running.size > 1) "Baixando ${running.size} arquivos" else first.entity.fileName
            val percent = fraction?.let { "${(it * PERCENT).toInt()}%" } ?: "…"
            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(NeonPalette.Panel)
                    .border(1.dp, NeonPalette.GlassStroke, shape)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(NeonIcons.Download, null, tint = NeonPalette.Red, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        title,
                        color = NeonPalette.TextHigh,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(percent, color = NeonPalette.TextMid, style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        color = NeonPalette.Red,
                        trackColor = NeonPalette.PanelHigh,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(
                        color = NeonPalette.Red,
                        trackColor = NeonPalette.PanelHigh,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
