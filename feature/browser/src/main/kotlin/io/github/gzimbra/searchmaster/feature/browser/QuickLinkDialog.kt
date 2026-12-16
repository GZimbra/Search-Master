package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.NeonPalette

/**
 * Criar ou editar um atalho da página inicial. Endereço sem esquema vira https; nome vazio vira o
 * host. Editando: mover para trás/frente, remover e restaurar os atalhos padrão.
 */
@Suppress("LongParameterList")
@Composable
internal fun QuickLinkDialog(
    initial: QuickLink?,
    onSave: (label: String, url: String) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
    onMoveBack: (() -> Unit)? = null,
    onMoveForward: (() -> Unit)? = null,
    onReset: (() -> Unit)? = null
) {
    var label by remember { mutableStateOf(initial?.label.orEmpty()) }
    var address by remember { mutableStateOf(initial?.url.orEmpty()) }
    val url = address.trim().takeIf { it.isNotEmpty() }?.let { AddressInput.toUrl(it) }
    val valid = url != null && (url.startsWith("https://") || url.startsWith("http://")) && ' ' !in address.trim()
    val done = { action: () -> Unit ->
        action()
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonPalette.Panel,
        title = { Text(if (initial == null) "Novo atalho" else "Editar atalho", color = NeonPalette.TextHigh) },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    if (url != null) done { onSave(label.trim().ifBlank { UrlDisplay.host(url) }, url) }
                }
            ) { Text("Salvar", color = if (valid) NeonPalette.Red else NeonPalette.TextLow) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar", color = NeonPalette.TextMid) } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(MAX_LABEL) },
                    label = { Text("Nome") },
                    singleLine = true,
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Endereço (ex.: exemplo.com)") },
                    singleLine = true,
                    isError = address.isNotBlank() && !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    colors = fieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (initial != null) EditActions(onMoveBack, onMoveForward, onDelete, onReset, done)
            }
        }
    )
}

private const val MAX_LABEL = 24

/** Ações de um atalho existente; cada uma fecha o diálogo. */
@Composable
private fun EditActions(
    onMoveBack: (() -> Unit)?,
    onMoveForward: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onReset: (() -> Unit)?,
    done: (() -> Unit) -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        onMoveBack?.let { TextButton(onClick = { done(it) }) { Text("◀ Mover", color = NeonPalette.TextHigh) } }
        onMoveForward?.let { TextButton(onClick = { done(it) }) { Text("Mover ▶", color = NeonPalette.TextHigh) } }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        onDelete?.let { TextButton(onClick = { done(it) }) { Text("Remover", color = NeonPalette.Red) } }
        onReset?.let { TextButton(onClick = { done(it) }) { Text("Restaurar padrão", color = NeonPalette.TextMid) } }
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = NeonPalette.Red,
    focusedLabelColor = NeonPalette.Red,
    cursorColor = NeonPalette.Red,
    focusedTextColor = NeonPalette.TextHigh,
    unfocusedTextColor = NeonPalette.TextHigh,
    unfocusedBorderColor = NeonPalette.GlassStroke,
    unfocusedLabelColor = NeonPalette.TextMid
)
