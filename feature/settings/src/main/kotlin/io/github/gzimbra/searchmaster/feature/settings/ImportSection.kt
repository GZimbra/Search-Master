package io.github.gzimbra.searchmaster.feature.settings

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.data.ImportReport
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.importer.ImportException
import kotlinx.coroutines.launch

// MIME aceitos no seletor. O curinga no fim existe porque vários gerenciadores de arquivo rotulam .csv/.html errado.
private val ImportMimeTypes = arrayOf(
    "application/zip",
    "application/x-zip-compressed",
    "text/html",
    "text/csv",
    "text/comma-separated-values",
    "application/json",
    "*/*"
)

private sealed interface ImportState {
    data object Idle : ImportState
    data object Running : ImportState
    data class Done(val report: ImportReport) : ImportState
    data class Failed(val message: String) : ImportState
}

private enum class ClearTarget(val label: String) {
    Bookmarks(
        "favoritos"
    ),
    History("o histórico"),
    Logins("as senhas")
}

@Composable
internal fun ImportSection(deps: SettingsDeps, onOpenLibrary: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ImportState>(ImportState.Idle) }
    var showHelp by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        state = ImportState.Running
        scope.launch {
            state = try {
                ImportState.Done(deps.importer.import { open(context, uri) })
            } catch (e: ImportException) {
                ImportState.Failed(e.message ?: "Falha na importação")
            } catch (e: SecurityException) {
                ImportState.Failed("Sem permissão para ler o arquivo: ${e.message}")
            }
        }
    }

    Section("IMPORTAR DO CHROME") {
        ActionItem(
            NeonIcons.Import,
            if (state == ImportState.Running) "Importando…" else "Selecionar arquivo",
            "Zip do Google Takeout, favoritos (.html) ou senhas (.csv)",
            enabled = state != ImportState.Running,
            onClick = { picker.launch(ImportMimeTypes) }
        )
        StatusLine(state)
        ActionItem(
            NeonIcons.Search,
            "Como exportar do Chrome",
            if (showHelp) "Toque para esconder" else "Passo a passo",
            onClick = { showHelp = !showHelp }
        )
        AnimatedVisibility(showHelp) { ExportHelp() }
    }
    DataSection(deps, onOpenLibrary)
}

@Composable
private fun DataSection(deps: SettingsDeps, onOpenLibrary: () -> Unit) {
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf<ClearTarget?>(null) }
    val bookmarkCount by deps.bookmarks.count.collectAsStateWithLifecycle(0)
    val historyCount by deps.history.count.collectAsStateWithLifecycle(0)
    val loginCount by deps.logins.count.collectAsStateWithLifecycle(0)

    Section("SEUS DADOS") {
        ActionItem(
            NeonIcons.Star,
            "Favoritos e histórico",
            "$bookmarkCount favoritos · $historyCount visitas",
            onClick = onOpenLibrary
        )
        ActionItem(NeonIcons.Key, "Senhas salvas", "$loginCount · cifradas no Android Keystore")
        ActionItem(NeonIcons.Delete, "Apagar favoritos", null, onClick = { confirmClear = ClearTarget.Bookmarks })
        ActionItem(NeonIcons.Delete, "Apagar histórico", null, onClick = { confirmClear = ClearTarget.History })
        ActionItem(NeonIcons.Delete, "Apagar senhas", "Destrói a chave de criptografia", onClick = {
            confirmClear =
                ClearTarget.Logins
        })
    }

    confirmClear?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmClear = null },
            containerColor = NeonPalette.Panel,
            title = { Text("Apagar ${target.label}?", color = NeonPalette.TextHigh) },
            text = { Text("Não dá para desfazer.", color = NeonPalette.TextMid) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = null
                    scope.launch {
                        when (target) {
                            ClearTarget.Bookmarks -> deps.bookmarks.clear()
                            ClearTarget.History -> deps.history.clear()
                            ClearTarget.Logins -> deps.logins.clear()
                        }
                    }
                }) { Text("Apagar", color = NeonPalette.Magenta) }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = null }) { Text("Cancelar", color = NeonPalette.TextMid) }
            }
        )
    }
}

private fun open(context: Context, uri: Uri) =
    context.contentResolver.openInputStream(uri) ?: throw ImportException("O provedor do arquivo não entregou dados")

@Composable
private fun StatusLine(state: ImportState) {
    val (text, color) = when (state) {
        ImportState.Idle, ImportState.Running -> return

        is ImportState.Done -> with(state.report) {
            buildString {
                append("Importado: $bookmarks favoritos, $visits visitas, $logins senhas.")
                if (duplicates > 0) append(" $duplicates já existiam.")
                if (skipped > 0) append(" $skipped ignorados (javascript:, chrome://, apps Android).")
                if (logins > 0) append(" Apague o CSV de senhas do aparelho: ele está em texto puro.")
            } to NeonPalette.Lime
        }

        is ImportState.Failed -> state.message to NeonPalette.Magenta
    }
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = color,
        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
    )
}

@Composable
private fun ExportHelp() {
    Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
        HelpBlock(
            "Favoritos e histórico (pelo celular)",
            """
            1. Abra takeout.google.com logado na sua conta.
            2. Toque em “Desmarcar tudo” e marque só “Chrome”.
            3. Próxima etapa → Enviar link por e-mail, .zip → Criar exportação.
            4. Baixe o zip do e-mail e selecione-o aqui. Não precisa descompactar.
            """.trimIndent()
        )
        HelpBlock(
            "Só favoritos (pelo Chrome do computador)",
            "Chrome → ⋮ → Favoritos e listas → Gerenciador de favoritos → ⋮ → Exportar favoritos. " +
                "Passe o .html para o celular e selecione-o aqui."
        )
        HelpBlock(
            "Senhas",
            "Android: Configurações → Google → Preenchimento automático → Gerenciador de senhas do Google → " +
                "⚙ → Exportar senhas. Ou passwords.google.com no computador → ⚙ → Exportar. " +
                "Selecione o .csv aqui e depois apague o arquivo: ele fica em texto puro."
        )
    }
}

@Composable
private fun HelpBlock(title: String, body: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = NeonPalette.TextHigh,
        modifier = Modifier.padding(top = 8.dp)
    )
    Text(
        body,
        style = MaterialTheme.typography.bodyMedium,
        color = NeonPalette.TextMid,
        modifier = Modifier.padding(top = 4.dp)
    )
}
