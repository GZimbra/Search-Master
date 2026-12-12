package io.github.gzimbra.searchmaster

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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

private enum class Overlay { None, Tabs, Settings, Library }

private const val OVERLAY_SCALE_FROM = 0.92f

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
    // Aba privada não guarda cookie: login do Google e links da biblioteca abrem em aba normal.
    val openInCurrentTab: (String) -> Unit = { url ->
        val tab = tabManager.state.value.selected
        if (tab != null && !tab.isPrivate) tab.session.loadUrl(url) else tabManager.open(url)
        dismiss()
    }

    BrowserScreen(
        tabManager = tabManager,
        onOpenTabs = { overlay = Overlay.Tabs },
        onOpenSettings = { overlay = Overlay.Settings },
        onOpenLibrary = { overlay = Overlay.Library }
    )
    AnimatedVisibility(
        visible = overlay == Overlay.Tabs,
        enter = fadeIn(tweenMotion(Motion.MEDIUM)) + scaleIn(motion(Motion.smooth()), OVERLAY_SCALE_FROM),
        exit = fadeOut(tweenMotion(Motion.FAST)) + scaleOut(tweenMotion(Motion.FAST), OVERLAY_SCALE_FROM)
    ) {
        TabsScreen(
            tabManager = tabManager,
            onSelect = {
                tabManager.select(it)
                dismiss()
            },
            onClose = {
                tabManager.close(it)
                if (tabManager.state.value.tabs.isEmpty()) tabManager.open(UrlDisplay.HOME_URL)
            },
            onNewTab = { private ->
                tabManager.open(UrlDisplay.HOME_URL, private = private)
                dismiss()
            },
            onDismiss = dismiss
        )
    }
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

/** Tela cheia que entra pela direita (configurações, biblioteca). */
@Composable
private fun SlideOverlay(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInHorizontally(motion(Motion.smooth())) { it } + fadeIn(tweenMotion()),
        exit = slideOutHorizontally(tweenMotion()) { it } + fadeOut(tweenMotion(Motion.FAST))
    ) { content() }
}
