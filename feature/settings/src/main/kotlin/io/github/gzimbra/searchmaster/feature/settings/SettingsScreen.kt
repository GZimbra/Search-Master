package io.github.gzimbra.searchmaster.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Esqueleto. Telas reais (privacidade, aparência, busca) entram nas Fases 3 e 4. */
@Composable
fun SettingsScreen(versionName: String, onBack: () -> Unit, modifier: Modifier = Modifier) {
    BackHandler(onBack = onBack)
    Column(modifier.fillMaxSize().padding(16.dp)) {
        TextButton(onClick = onBack) { Text("‹ Voltar") }
        Text("Configurações", style = MaterialTheme.typography.headlineSmall)
        Text("Search Master $versionName", style = MaterialTheme.typography.bodyMedium)
        Text("Motor: GeckoView", style = MaterialTheme.typography.bodyMedium)
    }
}
