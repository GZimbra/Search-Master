package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** [folderId] = pasta da barra onde o favorito está; null = solto na barra. */
@Immutable
data class BarBookmark(val id: Long, val title: String, val url: String, val folderId: Long? = null)

/** Pasta criada pelo usuário na barra de favoritos. */
@Immutable
data class BarFolder(val id: Long, val name: String, val items: List<BarBookmark>)

/** Favoritos para a barra; implementado no app sobre o banco. */
interface BookmarksBarSource {
    /** Preferência "mostrar barra de favoritos". */
    val visible: StateFlow<Boolean>
    val items: Flow<List<BarBookmark>>
    val folders: Flow<List<BarFolder>>

    fun isBookmarked(url: String): Flow<Boolean>

    suspend fun toggle(url: String, title: String)

    /** Cria a pasta e, se [moveBookmarkId] vier, já move o favorito. Retorna o erro para mostrar ou null. */
    suspend fun createFolder(name: String, moveBookmarkId: Long? = null): String?

    /** Retorna o erro para mostrar ou null. */
    suspend fun renameFolder(id: Long, name: String): String?

    /** [keepBookmarks]: os favoritos voltam soltos para a barra; senão são apagados. */
    suspend fun deleteFolder(id: Long, keepBookmarks: Boolean)

    /** [folderId] null = solto na barra. */
    suspend fun move(bookmarkId: Long, folderId: Long?)

    suspend fun remove(bookmarkId: Long)
}

private val ChipShape = RoundedCornerShape(percent = 50)
private val ChipMaxWidth = 150.dp

/**
 * Faixa rolável de favoritos sob a barra de endereço, adaptada ao toque: chips de 36 dp com
 * estrela no início para favoritar/desfavoritar a página atual. Pastas vêm antes dos favoritos
 * soltos; tocar abre a pasta, segurar um favorito abre as ações (mover, remover). O chip
 * "Pasta" no fim cria uma pasta nova.
 */
@Composable
internal fun BookmarksBar(
    folders: List<BarFolder>,
    items: List<BarBookmark>,
    currentBookmarked: Boolean,
    canBookmark: Boolean,
    onToggleCurrent: () -> Unit,
    onOpen: (String) -> Unit,
    actions: BookmarkFolderActions,
    modifier: Modifier = Modifier
) {
    var sheet by remember { mutableStateOf<BarSheet?>(null) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().height(44.dp).padding(start = 4.dp)
    ) {
        NeonIconButton(
            icon = if (currentBookmarked) NeonIcons.Star else NeonIcons.StarOutline,
            contentDescription = if (currentBookmarked) "Remover dos favoritos" else "Adicionar aos favoritos",
            onClick = onToggleCurrent,
            enabled = canBookmark,
            tint = if (currentBookmarked) NeonPalette.Red else NeonPalette.TextMid,
            size = 40.dp,
            iconSize = 20.dp
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            contentPadding = PaddingValues(start = 2.dp, end = 12.dp),
            modifier = Modifier.weight(1f)
        ) {
            if (folders.isEmpty() && items.isEmpty()) {
                item(key = "hint") {
                    Text(
                        "Toque na estrela para fixar a página aqui",
                        style = MaterialTheme.typography.bodySmall,
                        color = NeonPalette.TextLow,
                        modifier = Modifier.padding(start = 4.dp)
                    )
                }
            }
            items(folders, key = { "f${it.id}" }) { folder ->
                FolderChip(folder) { sheet = BarSheet.Folder(folder.id) }
            }
            items(items, key = { "b${it.id}" }) { mark ->
                BookmarkChip(mark, onOpen) { sheet = BarSheet.Bookmark(mark) }
            }
            item(key = "new-folder") { NewFolderChip { sheet = BarSheet.NewFolder(null) } }
        }
    }
    BarSheets(sheet, folders, onOpen, actions) { sheet = it }
}

@Composable
private fun BookmarkChip(item: BarBookmark, onOpen: (String) -> Unit, onLongPress: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(34.dp)
            .widthIn(max = ChipMaxWidth)
            .clip(ChipShape)
            .glass(ChipShape)
            .combinedClickable(
                role = Role.Button,
                onLongClickLabel = "Mover ou remover",
                onLongClick = onLongPress,
                onClick = { onOpen(item.url) }
            )
            .padding(start = 6.dp, end = 12.dp)
    ) {
        Monogram(item.url)
        Spacer(Modifier.width(6.dp))
        Text(
            item.title.ifBlank { UrlDisplay.host(item.url) },
            style = MaterialTheme.typography.labelMedium,
            color = NeonPalette.TextHigh,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun FolderChip(folder: BarFolder, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(34.dp)
            .widthIn(max = ChipMaxWidth)
            .clip(ChipShape)
            .glass(ChipShape)
            .background(NeonPalette.Red.copy(alpha = 0.08f), ChipShape)
            .combinedClickableCompat(onClick)
            .padding(start = 8.dp, end = 12.dp)
    ) {
        Icon(NeonIcons.Folder, null, tint = NeonPalette.Red, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(
            folder.name,
            style = MaterialTheme.typography.labelMedium,
            color = NeonPalette.TextHigh,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Spacer(Modifier.width(4.dp))
        Text(folder.items.size.toString(), style = MaterialTheme.typography.labelSmall, color = NeonPalette.TextLow)
    }
}

@Composable
private fun NewFolderChip(onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(34.dp)
            .clip(ChipShape)
            .combinedClickableCompat(onClick)
            .padding(horizontal = 10.dp)
    ) {
        Icon(NeonIcons.Add, null, tint = NeonPalette.TextMid, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Pasta", style = MaterialTheme.typography.labelMedium, color = NeonPalette.TextMid)
    }
}

private fun Modifier.combinedClickableCompat(onClick: () -> Unit): Modifier =
    combinedClickable(role = Role.Button, onLongClick = onClick, onClick = onClick)

@Composable
internal fun Monogram(url: String) {
    Text(
        UrlDisplay.monogram(url),
        color = NeonPalette.Red,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .size(22.dp)
            .background(NeonPalette.Red.copy(alpha = 0.16f), CircleShape)
            .padding(top = 3.dp),
        textAlign = TextAlign.Center
    )
}
