package io.github.gzimbra.searchmaster

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import io.github.gzimbra.searchmaster.designsystem.SearchMasterTheme
import io.github.gzimbra.searchmaster.engine.LocalBrowserEngine
import io.github.gzimbra.searchmaster.feature.browser.BrowserScreen
import io.github.gzimbra.searchmaster.feature.settings.SettingsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as SearchMasterApplication
        val engine = app.engine
        val tabManager = app.tabManager
        if (tabManager.state.value.tabs.isEmpty()) tabManager.open(HOME_URL)

        setContent {
            SearchMasterTheme {
                CompositionLocalProvider(LocalBrowserEngine provides engine) {
                    Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
                        var showSettings by rememberSaveable { mutableStateOf(false) }
                        if (showSettings) {
                            SettingsScreen(versionName = BuildConfig.VERSION_NAME, onBack = { showSettings = false })
                        } else {
                            BrowserScreen(tabManager = tabManager, onOpenSettings = { showSettings = true })
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val HOME_URL = "https://example.com"
    }
}
