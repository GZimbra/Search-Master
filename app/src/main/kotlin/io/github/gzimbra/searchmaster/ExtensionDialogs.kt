package io.github.gzimbra.searchmaster

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.ExtensionPrompt
import io.github.gzimbra.searchmaster.engine.LocalBrowserEngine
import kotlinx.coroutines.CompletableDeferred

/** Pedido de extensão e a resposta que o motor espera. */
class PendingPrompt(val prompt: ExtensionPrompt) {
    val answer = CompletableDeferred<Boolean>()
}

private const val POPUP_HEIGHT = 0.75f

/** Diálogos de extensões por cima de qualquer tela do navegador. */
@Composable
fun ExtensionDialogs(host: AppEngineHost) {
    val pending by host.extensionPrompt.collectAsStateWithLifecycle()
    val popup by host.extensionPopup.collectAsStateWithLifecycle()
    popup?.let { ExtensionPopup(it, host::closeExtensionPopup) }
    pending?.let { PermissionDialog(it) }
}

@Composable
private fun PermissionDialog(pending: PendingPrompt) {
    val prompt = pending.prompt
    val (title, action) = when (prompt.kind) {
        ExtensionPrompt.Kind.Install -> "Instalar ${prompt.name}?" to "Instalar"
        ExtensionPrompt.Kind.Update -> "${prompt.name} quer mais permissões para atualizar" to "Permitir"
        ExtensionPrompt.Kind.Optional -> "${prompt.name} pede mais uma permissão" to "Permitir"
    }
    AlertDialog(
        onDismissRequest = { pending.answer.complete(false) },
        containerColor = NeonPalette.Panel,
        titleContentColor = NeonPalette.TextHigh,
        textContentColor = NeonPalette.TextMid,
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                if (prompt.permissions.isEmpty()) {
                    Text("Não pede acesso a dados dos sites.")
                } else {
                    Text("Ela vai poder:", color = NeonPalette.TextHigh)
                    prompt.permissions.forEach { Text("• $it") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { pending.answer.complete(true) }) { Text(action, color = NeonPalette.TextHigh) }
        },
        dismissButton = {
            TextButton(onClick = { pending.answer.complete(false) }) { Text("Cancelar", color = NeonPalette.TextMid) }
        }
    )
}

/** Janela do botão da extensão (o painel do uBlock Origin, por exemplo). */
@Composable
private fun ExtensionPopup(session: EngineSession, onClose: () -> Unit) {
    val renderer = LocalBrowserEngine.current.viewRenderer
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(POPUP_HEIGHT)
                .clip(RoundedCornerShape(16.dp))
                .background(NeonPalette.Panel)
        ) {
            TextButton(onClick = onClose) { Text("Fechar", color = NeonPalette.TextHigh) }
            renderer.Render(session, Modifier.fillMaxWidth().weight(1f))
        }
    }
}
