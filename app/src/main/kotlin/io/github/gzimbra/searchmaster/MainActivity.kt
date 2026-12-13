package io.github.gzimbra.searchmaster

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.LocalHomeWallpaperStore
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.SearchMasterTheme
import io.github.gzimbra.searchmaster.designsystem.motion
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.LocalBrowserEngine
import io.github.gzimbra.searchmaster.feature.browser.BrowserScreen
import io.github.gzimbra.searchmaster.feature.library.LibraryScreen
import io.github.gzimbra.searchmaster.feature.settings.SettingsScreen
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import io.github.gzimbra.searchmaster.feature.tabs.TabsScreen
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private enum class Overlay { None, Tabs, Settings, Library }

/** Grade "afasta" da página ao abrir e "mergulha" na aba ao escolher: escala > 1 nas duas pontas. */
private const val TABS_ZOOM = 1.08f
private const val TABS_ENTER_MS = 260
private const val TABS_EXIT_MS = 220

/** Tempo máximo segurando a grade até a aba escolhida pintar o primeiro quadro. */
private const val FIRST_PAINT_TIMEOUT_MS = 450L

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Ícones claros nas barras do sistema: o app é sempre escuro.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        val app = application as SearchMasterApplication
        val engine = app.engine
        val tabManager = app.tabManager
        if (tabManager.state.value.tabs.isEmpty()) tabManager.open(UrlDisplay.HOME_URL)

        setContent {
            SearchMasterTheme {
                CompositionLocalProvider(
                    LocalBrowserEngine provides engine,
                    LocalHomeWallpaperStore provides app.wallpaperStore
                ) {
                    Box(Modifier.fillMaxSize().background(NeonPalette.Void).safeDrawingPadding()) {
                        AppContent(app, tabManager)
                    }
                }
            }
        }
    }
}

/**
 * O navegador fica sempre composto; abas e configurações sobem por cima. Assim a GeckoView
 * (SurfaceView) não é destruída e religada a cada troca de tela, e a transição não depende de
 * animar a superfície do motor, que ignora alpha/escala do Compose.
 */
@Composable
private fun AppContent(app: SearchMasterApplication, tabManager: TabManager) {
    var overlay by rememberSaveable { mutableStateOf(Overlay.None) }
    val dismiss = { overlay = Overlay.None }
    val scope = rememberCoroutineScope()
    val openTabs: () -> Unit = {
        // Foto da aba atual antes de a grade cobrir; chega à grade alguns ms depois, com crossfade.
        scope.launch { tabManager.captureSelected() }
        overlay = Overlay.Tabs
    }
    // Aba privada não guarda cookie: login do Google e links da biblioteca abrem em aba normal.
    val openInCurrentTab: (String) -> Unit = { url ->
        val tab = tabManager.state.value.selected
        if (tab != null && !tab.isPrivate) tab.session.loadUrl(url) else tabManager.open(url)
        dismiss()
    }

    BrowserScreen(
        tabManager = tabManager,
        onOpenTabs = openTabs,
        onOpenSettings = { overlay = Overlay.Settings },
        onOpenLibrary = { overlay = Overlay.Library },
        suggestionSource = app.suggestions
    )
    TabsOverlay(visible = overlay == Overlay.Tabs, tabManager = tabManager, onDismiss = dismiss)
    SlideOverlay(visible = overlay == Overlay.Settings) {
        SettingsScreen(
            versionName = BuildConfig.VERSION_NAME,
            deps = app.settingsDeps,
            onOpenUrl = openInCurrentTab,
            onOpenLibrary = { overlay = Overlay.Library },
            onBack = dismiss
        )
    }
    SlideOverlay(visible = overlay == Overlay.Library) {
        LibraryScreen(
            bookmarks = app.bookmarks,
            history = app.history,
            onOpen = openInCurrentTab,
            onBack = dismiss
        )
    }
}

/** Grade de abas por cima do navegador. */
@Composable
private fun TabsOverlay(visible: Boolean, tabManager: TabManager, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var switching by remember { mutableStateOf(false) }
    // A grade só sai depois que a aba escolhida pintou: sem quadro preto entre a grade e a página.
    val selectTab: (String) -> Unit = { id ->
        if (!switching) {
            switching = true
            val changed = tabManager.state.value.selectedId != id
            tabManager.select(id)
            scope.launch {
                if (changed) {
                    // Dois quadros: o renderer liga a sessão nova na view antes de esperar a pintura.
                    withFrameNanos { }
                    withFrameNanos { }
                    withTimeoutOrNull(FIRST_PAINT_TIMEOUT_MS) {
                        tabManager.state.value.selected?.session?.awaitFirstPaint()
                    }
                }
                onDismiss()
                switching = false
            }
        }
    }
    AnimatedVisibility(
        visible = visible,
        // Mesma curva e duração para alpha e escala: sem o descompasso de mola + tween que tremia.
        enter = fadeIn(motion(tween(TABS_ENTER_MS, easing = LinearOutSlowInEasing))) +
            scaleIn(motion(tween(TABS_ENTER_MS, easing = FastOutSlowInEasing)), initialScale = TABS_ZOOM),
        exit = fadeOut(motion(tween(TABS_EXIT_MS, easing = FastOutLinearInEasing))) +
            scaleOut(motion(tween(TABS_EXIT_MS, easing = FastOutSlowInEasing)), targetScale = TABS_ZOOM)
    ) {
        TabsScreen(
            tabManager = tabManager,
            onSelect = selectTab,
            onClose = {
                tabManager.close(it)
                if (tabManager.state.value.tabs.isEmpty()) tabManager.open(UrlDisplay.HOME_URL)
            },
            onNewTab = { private ->
                tabManager.open(UrlDisplay.HOME_URL, private = private)
                onDismiss()
            },
            onDismiss = onDismiss
        )
    }
}

/** Tela cheia que entra pela direita (configurações, biblioteca). */
@Composable
private fun SlideOverlay(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(motion(Motion.smooth())) { it } + fadeIn(tweenMotion()),
        exit = slideOutHorizontally(tweenMotion()) { it } + fadeOut(tweenMotion(Motion.FAST))
    ) { content() }
}
