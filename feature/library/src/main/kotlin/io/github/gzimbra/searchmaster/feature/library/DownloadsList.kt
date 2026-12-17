package io.github.gzimbra.searchmaster.feature.library

import android.text.format.Formatter
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.data.DownloadEntity
import io.github.gzimbra.searchmaster.data.DownloadItem
import io.github.gzimbra.searchmaster.data.DownloadRepository
import io.github.gzimbra.searchmaster.data.DownloadStatus
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import java.net.URI
import java.text.DateFormat
import java.util.Date

/** O que a lista de downloads pede ao app: abrir arquivo, cancelar, apagar, baixar de novo. */
class DownloadsUi(
    val repo: DownloadRepository,
    val onOpen: (DownloadEntity) -> Unit,
    val onCancel: (Long) -> Unit,
    /** deleteFile = apaga também o arquivo da pasta Downloads. */
    val onRemove: (DownloadEntity, Boolean) -> Unit,
    val onClearFinished: () -> Unit,
    /** Abre a URL de origem numa aba: o site baixa de novo. */
    val onRetry: (String) -> Unit
)

@Composable
internal fun DownloadsList(ui: DownloadsUi) {
    val items by ui.repo.items.collectAsStateWithLifecycle(emptyList())
    if (items.isEmpty()) {
        Empty("Nenhum download ainda. Arquivos baixados aparecem aqui, com progresso e atalho para abrir.")
        return
    }
    Column(Modifier.fillMaxSize()) {
        if (items.any { it.status != DownloadStatus.Running }) {
            TextButton(onClick = ui.onClearFinished, modifier = Modifier.padding(start = 12.dp, top = 4.dp)) {
                Text("Limpar lista (mantém os arquivos)", color = NeonPalette.Red)
            }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(items, key = { it.id }) { DownloadRow(it, ui) }
        }
    }
}

@Composable
private fun DownloadRow(item: DownloadItem, ui: DownloadsUi) {
    val context = LocalContext.current
    val e = item.entity
    var menu by remember { mutableStateOf(false) }
    val primary: () -> Unit = when (item.status) {
        DownloadStatus.Done -> { { ui.onOpen(e) } }
        DownloadStatus.Running -> { { menu = true } }
        DownloadStatus.Failed, DownloadStatus.Canceled -> { { ui.onRetry(e.url) } }
    }
    Box {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = primary, onLongClick = { menu = true })
                .padding(start = 24.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)
        ) {
            val failed = item.status == DownloadStatus.Failed || item.status == DownloadStatus.Canceled
            Icon(
                when {
                    failed -> NeonIcons.Error
                    item.status == DownloadStatus.Done -> NeonIcons.Document
                    else -> NeonIcons.Download
                },
                null,
                tint = if (failed) NeonPalette.TextLow else NeonPalette.Red,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(e.fileName, color = NeonPalette.TextHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    statusLine(item) { Formatter.formatShortFileSize(context, it) },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.status == DownloadStatus.Failed) NeonPalette.Warning else NeonPalette.TextMid,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (item.status == DownloadStatus.Running) {
                    Spacer(Modifier.height(6.dp))
                    val fraction = item.fraction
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
            if (item.status == DownloadStatus.Running) {
                IconButton(onClick = { ui.onCancel(e.id) }) {
                    Icon(NeonIcons.Close, "Cancelar download", tint = NeonPalette.TextMid)
                }
            } else {
                IconButton(onClick = { menu = true }) {
                    Icon(NeonIcons.More, "Opções", tint = NeonPalette.TextMid)
                }
            }
        }
        DownloadMenu(item, ui, expanded = menu, onDismiss = { menu = false })
    }
}

@Composable
private fun DownloadMenu(item: DownloadItem, ui: DownloadsUi, expanded: Boolean, onDismiss: () -> Unit) {
    val e = item.entity
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss, containerColor = NeonPalette.Panel) {
        when (item.status) {
            DownloadStatus.Running -> MenuEntry("Cancelar download", onDismiss) { ui.onCancel(e.id) }
            DownloadStatus.Done -> {
                MenuEntry("Abrir", onDismiss) { ui.onOpen(e) }
                MenuEntry("Baixar de novo", onDismiss) { ui.onRetry(e.url) }
                MenuEntry("Remover da lista", onDismiss) { ui.onRemove(e, false) }
                MenuEntry("Apagar arquivo", onDismiss) { ui.onRemove(e, true) }
            }
            DownloadStatus.Failed, DownloadStatus.Canceled -> {
                MenuEntry("Tentar de novo", onDismiss) { ui.onRetry(e.url) }
                MenuEntry("Remover da lista", onDismiss) { ui.onRemove(e, false) }
            }
        }
    }
}

@Composable
private fun MenuEntry(label: String, onDismiss: () -> Unit, action: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, color = NeonPalette.TextHigh) },
        onClick = {
            onDismiss()
            action()
        }
    )
}

/** "Baixando · 12 MB de 40 MB · 30%", "40 MB · site.com · 17/12 01:50", "Falhou: motivo". */
internal fun statusLine(item: DownloadItem, size: (Long) -> String): String {
    val e = item.entity
    val host = runCatching { URI(e.url).host }.getOrNull()?.removePrefix("www.")
    return when (item.status) {
        DownloadStatus.Running -> buildString {
            append("Baixando · ").append(size(item.bytes))
            if (e.totalBytes > 0) append(" de ").append(size(e.totalBytes))
            item.fraction?.let { append(" · ").append((it * PERCENT).toInt()).append('%') }
        }
        DownloadStatus.Done -> listOfNotNull(
            size(e.downloadedBytes),
            host,
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(e.finishedAt ?: e.startedAt))
        ).joinToString(" · ")
        DownloadStatus.Failed -> "Falhou: ${e.error.orEmpty()} · toque para tentar de novo"
        DownloadStatus.Canceled -> "Cancelado · toque para baixar de novo"
    }
}

private const val PERCENT = 100
