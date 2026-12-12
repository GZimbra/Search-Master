package io.github.gzimbra.searchmaster.feature.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.engine.EngineSessionState
import io.github.gzimbra.searchmaster.engine.LocalBrowserEngine
import io.github.gzimbra.searchmaster.feature.tabs.TabManager

private const val PERCENT = 100f

@Composable
fun BrowserScreen(tabManager: TabManager, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    val engine = LocalBrowserEngine.current
    val tabs by tabManager.state.collectAsStateWithLifecycle()
    val session = tabs.selected?.session ?: return
    val state by session.state.collectAsStateWithLifecycle()

    BackHandler(enabled = state.canGoBack) { session.goBack() }

    Column(modifier.fillMaxSize()) {
        Toolbar(
            state = state,
            onSubmit = { session.loadUrl(AddressInput.toUrl(it)) },
            onBack = session::goBack,
            onForward = session::goForward,
            onReload = { if (state.isLoading) session.stop() else session.reload() },
            onOpenSettings = onOpenSettings
        )
        if (state.isLoading) {
            LinearProgressIndicator(progress = { state.progress / PERCENT }, modifier = Modifier.fillMaxWidth())
        }
        engine.viewRenderer.Render(session, Modifier.fillMaxSize())
    }
}

@Composable
private fun Toolbar(
    state: EngineSessionState,
    onSubmit: (String) -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
    onOpenSettings: () -> Unit
) {
    var text by remember { mutableStateOf(state.url) }
    LaunchedEffect(state.url) { text = state.url }
    val focus = LocalFocusManager.current

    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack, enabled = state.canGoBack) { Text("‹") }
        TextButton(onClick = onForward, enabled = state.canGoForward) { Text("›") }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            singleLine = true,
            leadingIcon = if (state.isSecure) ({ Text("🔒") }) else null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = {
                focus.clearFocus()
                onSubmit(text)
            }),
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onReload) { Text(if (state.isLoading) "✕" else "↻") }
        TextButton(onClick = onOpenSettings) { Text("⋮") }
    }
}
