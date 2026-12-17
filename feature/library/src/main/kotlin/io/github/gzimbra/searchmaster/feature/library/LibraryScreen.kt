package io.github.gzimbra.searchmaster.feature.library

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.data.BookmarkEntity
import io.github.gzimbra.searchmaster.data.BookmarkRepository
import io.github.gzimbra.searchmaster.data.HistoryRepository
import io.github.gzimbra.searchmaster.designsystem.AuroraBackground
import io.github.gzimbra.searchmaster.designsystem.GradientText
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import java.text.DateFormat
import java.util.Date

enum class LibraryTab { Bookmarks, History, Downloads }

/** Favoritos (navegação por pastas, como no Chrome), histórico com busca e downloads. */
@Composable
fun LibraryScreen(
    bookmarks: BookmarkRepository,
    history: HistoryRepository,
    downloads: DownloadsUi,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    initialTab: LibraryTab = LibraryTab.Bookmarks
) {
    var tab by rememberSaveable(initialTab) { mutableStateOf(initialTab) }
    // Pasta atual como lista de segmentos; vazia = raiz.
    var folder by rememberSaveable { mutableStateOf(listOf<String>()) }
    var query by rememberSaveable { mutableStateOf("") }

    BackHandler {
        if (tab == LibraryTab.Bookmarks && folder.isNotEmpty()) folder = folder.dropLast(1) else onBack()
    }

    Box(modifier.fillMaxSize().background(NeonPalette.Void)) {
        AuroraBackground(Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) {
                NeonIconButton(NeonIcons.Back, "Voltar", onBack)
                Spacer(Modifier.width(4.dp))
                GradientText("Biblioteca", style = MaterialTheme.typography.headlineMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 16.dp)) {
                TabChip("Favoritos", tab == LibraryTab.Bookmarks) { tab = LibraryTab.Bookmarks }
                TabChip("Histórico", tab == LibraryTab.History) { tab = LibraryTab.History }
                TabChip("Downloads", tab == LibraryTab.Downloads) { tab = LibraryTab.Downloads }
            }
            when (tab) {
                LibraryTab.Bookmarks -> BookmarkList(bookmarks, folder, onEnter = { folder = it }, onOpen = onOpen)
                LibraryTab.History -> HistoryList(history, query, onQuery = { query = it }, onOpen = onOpen)
                LibraryTab.Downloads -> DownloadsList(downloads)
            }
        }
    }
}

@Composable
private fun TabChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            labelColor = NeonPalette.TextMid,
            selectedLabelColor = NeonPalette.Void,
            selectedContainerColor = NeonPalette.Red
        )
    )
}

@Composable
private fun BookmarkList(
    repo: BookmarkRepository,
    folder: List<String>,
    onEnter: (List<String>) -> Unit,
    onOpen: (String) -> Unit
) {
    val all by repo.all.collectAsStateWithLifecycle(emptyList())
    val view = remember(all, folder) { FolderView.of(all, folder) }

    if (all.isEmpty()) {
        Empty("Nenhum favorito. Importe do Chrome em Configurações → Importar do Chrome.")
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
        if (folder.isNotEmpty()) {
            item {
                Text(
                    folder.joinToString(" › "),
                    style = MaterialTheme.typography.labelLarge,
                    color = NeonPalette.Red,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                )
            }
            item { Line(NeonIcons.Back, "..", null) { onEnter(folder.dropLast(1)) } }
        }
        items(view.subfolders, key = { "f:$it" }) { name ->
            Line(NeonIcons.Folder, name, null) { onEnter(folder + name) }
        }
        items(view.items, key = { "b:${it.id}" }) { b ->
            Line(NeonIcons.Star, b.title, b.url) { onOpen(b.url) }
        }
    }
}

@Composable
private fun HistoryList(repo: HistoryRepository, query: String, onQuery: (String) -> Unit, onOpen: (String) -> Unit) {
    val visits by remember(query) { repo.recent(query) }.collectAsStateWithLifecycle(emptyList())
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            singleLine = true,
            placeholder = { Text("Buscar no histórico") },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = NeonPalette.TextHigh,
                unfocusedTextColor = NeonPalette.TextHigh,
                focusedBorderColor = NeonPalette.Red,
                unfocusedBorderColor = NeonPalette.GlassStroke
            ),
            modifier = Modifier.fillMaxWidth().padding(16.dp)
        )
        if (visits.isEmpty()) {
            Empty(if (query.isBlank()) "Histórico vazio." else "Nada encontrado.")
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(visits, key = { it.id }) { v ->
                Line(NeonIcons.History, v.title.ifBlank { v.url }, "${format.format(Date(v.visitedAt))} · ${v.url}") {
                    onOpen(v.url)
                }
            }
        }
    }
}

@Composable
private fun Line(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp)
    ) {
        Icon(icon, null, tint = NeonPalette.Red, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = NeonPalette.TextHigh, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = NeonPalette.TextMid,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
internal fun Empty(text: String) {
    Text(text, color = NeonPalette.TextMid, modifier = Modifier.padding(24.dp))
}

/** Conteúdo direto de uma pasta: subpastas (ordem de primeira aparição) e favoritos. */
internal class FolderView(val subfolders: List<String>, val items: List<BookmarkEntity>) {
    companion object {
        fun of(all: List<BookmarkEntity>, path: List<String>): FolderView {
            val subfolders = LinkedHashSet<String>()
            val items = mutableListOf<BookmarkEntity>()
            for (b in all) {
                val segments = if (b.folder.isEmpty()) {
                    emptyList()
                } else {
                    b.folder.split(
                        BookmarkRepository.FOLDER_SEPARATOR
                    )
                }
                if (segments.size < path.size || segments.subList(0, path.size) != path) continue
                if (segments.size == path.size) items += b else subfolders += segments[path.size]
            }
            return FolderView(subfolders.toList(), items)
        }
    }
}
