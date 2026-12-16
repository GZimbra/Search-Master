package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** O que está aberto sobre a barra de favoritos. */
@Immutable
internal sealed interface BarSheet {
    data class Folder(val id: Long) : BarSheet
    data class Bookmark(val mark: BarBookmark) : BarSheet
    data class NewFolder(val moveBookmarkId: Long?) : BarSheet
    data class Rename(val folder: BarFolder) : BarSheet
    data class Delete(val folder: BarFolder) : BarSheet
}

/** Operações de pasta rodando no escopo da tela; o resultado (erro ou null) volta na main. */
@Stable
internal class BookmarkFolderActions(private val source: BookmarksBarSource, private val scope: CoroutineScope) {
    fun create(name: String, moveBookmarkId: Long?, onResult: (String?) -> Unit) {
        scope.launch { onResult(source.createFolder(name, moveBookmarkId)) }
    }

    fun rename(id: Long, name: String, onResult: (String?) -> Unit) {
        scope.launch { onResult(source.renameFolder(id, name)) }
    }

    fun delete(id: Long, keepBookmarks: Boolean) {
        scope.launch { source.deleteFolder(id, keepBookmarks) }
    }

    fun move(bookmarkId: Long, folderId: Long?) {
        scope.launch { source.move(bookmarkId, folderId) }
    }

    fun remove(bookmarkId: Long) {
        scope.launch { source.remove(bookmarkId) }
    }
}

@Composable
internal fun BarSheets(
    sheet: BarSheet?,
    folders: List<BarFolder>,
    onOpen: (String) -> Unit,
    actions: BookmarkFolderActions,
    show: (BarSheet?) -> Unit
) {
    val close = { show(null) }
    when (sheet) {
        null -> Unit

        is BarSheet.Folder -> {
            // Lê da lista atual: depois de renomear/mover, a folha já mostra o novo estado.
            val folder = folders.firstOrNull { it.id == sheet.id }
            if (folder == null) {
                LaunchedEffect(Unit) { close() }
            } else {
                FolderSheet(folder, onOpen = { url ->
                    close()
                    onOpen(url)
                }, show = show)
            }
        }

        is BarSheet.Bookmark -> BookmarkSheet(sheet.mark, folders, onOpen, actions, show)

        is BarSheet.NewFolder -> FolderNameDialog("Nova pasta", "", onDismiss = close) { name, onError ->
            actions.create(name, sheet.moveBookmarkId) { error -> if (error == null) close() else onError(error) }
        }

        is BarSheet.Rename -> {
            val folder = sheet.folder
            FolderNameDialog("Renomear pasta", folder.name, onDismiss = close) { name, onError ->
                actions.rename(folder.id, name) { error ->
                    if (error == null) show(BarSheet.Folder(folder.id)) else onError(error)
                }
            }
        }

        is BarSheet.Delete -> DeleteFolderDialog(sheet.folder, onDismiss = close) { keep ->
            actions.delete(sheet.folder.id, keep)
            close()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarBottomSheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NeonPalette.Panel,
        contentColor = NeonPalette.TextHigh
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 12.dp)) { content() }
    }
}

@Composable
private fun FolderSheet(folder: BarFolder, onOpen: (String) -> Unit, show: (BarSheet?) -> Unit) {
    BarBottomSheet(onDismiss = { show(null) }) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 20.dp, end = 8.dp)) {
            Icon(NeonIcons.Folder, null, tint = NeonPalette.Red, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                folder.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { show(BarSheet.Rename(folder)) }) { Text("Renomear", color = NeonPalette.TextHigh) }
            TextButton(onClick = { show(BarSheet.Delete(folder)) }) { Text("Excluir", color = NeonPalette.Red) }
        }
        if (folder.items.isEmpty()) {
            Text(
                "Pasta vazia. Segure um favorito na barra e escolha esta pasta para movê-lo.",
                style = MaterialTheme.typography.bodyMedium,
                color = NeonPalette.TextMid,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
            )
        } else {
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                items(folder.items, key = { it.id }) { mark ->
                    BookmarkRow(mark, onClick = { onOpen(mark.url) }, onMore = { show(BarSheet.Bookmark(mark)) })
                }
            }
        }
    }
}

@Composable
private fun BookmarkRow(mark: BarBookmark, onClick: () -> Unit, onMore: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 20.dp, top = 4.dp, bottom = 4.dp)
    ) {
        Monogram(mark.url)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                mark.title.ifBlank { UrlDisplay.host(mark.url) },
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                UrlDisplay.host(mark.url),
                style = MaterialTheme.typography.bodySmall,
                color = NeonPalette.TextLow,
                maxLines = 1
            )
        }
        NeonIconButton(
            NeonIcons.More,
            "Mover ou remover",
            onMore,
            tint = NeonPalette.TextMid,
            size = 44.dp,
            iconSize = 20.dp
        )
    }
}

@Composable
private fun BookmarkSheet(
    mark: BarBookmark,
    folders: List<BarFolder>,
    onOpen: (String) -> Unit,
    actions: BookmarkFolderActions,
    show: (BarSheet?) -> Unit
) {
    val close = { show(null) }
    BarBottomSheet(onDismiss = close) {
        Text(
            mark.title.ifBlank { UrlDisplay.host(mark.url) },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Text(
            UrlDisplay.host(mark.url),
            style = MaterialTheme.typography.bodySmall,
            color = NeonPalette.TextLow,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
        )
        SheetAction("Abrir", NeonIcons.Globe) {
            close()
            onOpen(mark.url)
        }
        SheetAction("Remover dos favoritos", NeonIcons.Delete) {
            actions.remove(mark.id)
            close()
        }
        Text(
            "Mover para",
            style = MaterialTheme.typography.labelLarge,
            color = NeonPalette.Red,
            modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp)
        )
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
            if (mark.folderId != null) {
                item(key = "bar") {
                    SheetAction("Barra de favoritos (sem pasta)", NeonIcons.Star) {
                        actions.move(mark.id, null)
                        close()
                    }
                }
            }
            items(folders.filter { it.id != mark.folderId }, key = { it.id }) { folder ->
                SheetAction(folder.name, NeonIcons.Folder) {
                    actions.move(mark.id, folder.id)
                    close()
                }
            }
            item(key = "new") { SheetAction("Nova pasta…", NeonIcons.Add) { show(BarSheet.NewFolder(mark.id)) } }
        }
    }
}

@Composable
private fun SheetAction(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp)
    ) {
        Icon(icon, null, tint = NeonPalette.Red, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(16.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Nome da pasta; o erro do banco (nome repetido/reservado) aparece embaixo do campo. */
@Composable
private fun FolderNameDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (name: String, onError: (String) -> Unit) -> Unit
) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length))) }
    var error by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val valid = value.text.isNotBlank()
    val save: () -> Unit = {
        if (valid) onSave(value.text) { error = it }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonPalette.Panel,
        title = { Text(title, color = NeonPalette.TextHigh) },
        confirmButton = {
            TextButton(enabled = valid, onClick = save) {
                Text("Salvar", color = if (valid) NeonPalette.Red else NeonPalette.TextLow)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = NeonPalette.TextMid) } },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = {
                    value = it
                    error = null
                },
                label = { Text("Nome da pasta") },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(onDone = { save() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NeonPalette.Red,
                    focusedLabelColor = NeonPalette.Red,
                    cursorColor = NeonPalette.Red,
                    focusedTextColor = NeonPalette.TextHigh,
                    unfocusedTextColor = NeonPalette.TextHigh,
                    unfocusedBorderColor = NeonPalette.GlassStroke,
                    unfocusedLabelColor = NeonPalette.TextMid
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus)
            )
        }
    )
}

@Composable
private fun DeleteFolderDialog(folder: BarFolder, onDismiss: () -> Unit, onDelete: (keepBookmarks: Boolean) -> Unit) {
    val count = folder.items.size
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonPalette.Panel,
        title = { Text("Excluir \"${folder.name}\"?", color = NeonPalette.TextHigh) },
        text = {
            Text(
                when (count) {
                    0 -> "A pasta está vazia."
                    1 -> "Ela tem 1 favorito. Ele pode voltar para a barra ou ser apagado junto."
                    else -> "Ela tem $count favoritos. Eles podem voltar para a barra ou ser apagados junto."
                },
                color = NeonPalette.TextMid
            )
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (count > 0) {
                    TextButton(onClick = { onDelete(true) }) {
                        Text("Excluir e manter favoritos", color = NeonPalette.TextHigh)
                    }
                }
                TextButton(onClick = { onDelete(false) }) {
                    Text(if (count > 0) "Excluir pasta e favoritos" else "Excluir", color = NeonPalette.Red)
                }
                TextButton(onClick = onDismiss) { Text("Cancelar", color = NeonPalette.TextMid) }
            }
        }
    )
}
