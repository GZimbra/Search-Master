package io.github.gzimbra.searchmaster.feature.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.LocalBrowserEngine
import io.github.gzimbra.searchmaster.feature.tabs.TabManager

@Composable
fun BrowserScreen(
    tabManager: TabManager,
    onOpenTabs: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier
) {
    val engine = LocalBrowserEngine.current
    val tabs by tabManager.state.collectAsStateWithLifecycle()
    val tab = tabs.selected ?: return
    val session = tab.session
    val state by session.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }

    val sink = remember { FocusRequester() }
    val dismissInput = rememberInputDismisser(sink)
    val navigate: (String) -> Unit = { url ->
        dismissInput()
        session.loadUrl(url)
    }

    BackHandler(enabled = state.canGoBack && !editing) { session.goBack() }

    Column(modifier.fillMaxSize().background(NeonPalette.Void)) {
        InputFocusSink(sink)
        AddressBar(
            dismissInput = dismissInput,
            state = state,
            isPrivate = tab.isPrivate,
            onSubmit = { navigate(AddressInput.toUrl(it)) },
            onReloadOrStop = { if (state.isLoading) session.stop() else session.reload() },
            onEditingChange = { editing = it }
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            engine.viewRenderer.Render(session, Modifier.fillMaxSize())
            HomeOverlay(visible = UrlDisplay.isHome(state.url), isPrivate = tab.isPrivate, onOpen = navigate)
            // Sobre a página, sem ocupar altura: o conteúdo não pula ao começar/terminar o carregamento.
            LoadProgress(state.isLoading, state.progress, Modifier.align(Alignment.TopCenter))
        }
        AnimatedVisibility(
            visible = !editing,
            enter = expandVertically(tweenMotion()) + fadeIn(tweenMotion()),
            exit = shrinkVertically(tweenMotion()) + fadeOut(tweenMotion(Motion.FAST))
        ) {
            BottomDock(
                state = state,
                tabCount = tabs.tabs.size,
                actions = DockActions(
                    onBack = session::goBack,
                    onForward = session::goForward,
                    onHome = { navigate(UrlDisplay.HOME_URL) },
                    onTabs = onOpenTabs,
                    onNewTab = { tabManager.open(UrlDisplay.HOME_URL) },
                    onNewPrivateTab = { tabManager.open(UrlDisplay.HOME_URL, private = true) },
                    onLibrary = onOpenLibrary,
                    onSettings = onOpenSettings
                )
            )
        }
    }
}

@Composable
private fun HomeOverlay(visible: Boolean, isPrivate: Boolean, onOpen: (String) -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tweenMotion(Motion.SLOW)),
        exit = fadeOut(tweenMotion(Motion.MEDIUM))
    ) {
        HomePage(onOpen = onOpen, isPrivate = isPrivate)
    }
}
