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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.EngineSessionState
import io.github.gzimbra.searchmaster.engine.LocalBrowserEngine
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Espera entre teclas antes de consultar: digitação rápida gera uma requisição, não uma por letra. */
private const val SUGGEST_DEBOUNCE_MS = 150L

/** Depois do fim do carregamento, tempo para fontes/imagens assentarem antes da foto da aba. */
private const val THUMBNAIL_SETTLE_MS = 600L
private const val THUMBNAIL_BEFORE_SWITCH_MS = 250L

@Composable
fun BrowserScreen(
    tabManager: TabManager,
    onOpenTabs: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLibrary: () -> Unit,
    suggestionSource: SuggestionSource,
    modifier: Modifier = Modifier
) {
    val engine = LocalBrowserEngine.current
    val tabs by tabManager.state.collectAsStateWithLifecycle()
    val tab = tabs.selected ?: return
    val session = tab.session
    val state by session.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val fill = remember { AddressFill() }
    val scope = rememberCoroutineScope()
    val suggestions by rememberSuggestions(suggestionSource, if (editing) query else "")

    CaptureWhenLoaded(session, tabManager)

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
            onEditingChange = { editing = it },
            onQueryChange = { query = it },
            fill = fill
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            engine.viewRenderer.Render(session, Modifier.fillMaxSize())
            // Por aba: trocar de aba não dispara o fade da página inicial de uma aba para a outra.
            key(tab.id) {
                HomeOverlay(visible = UrlDisplay.isHome(state.url), isPrivate = tab.isPrivate, onOpen = navigate)
            }
            // Sobre a página, sem ocupar altura: o conteúdo não pula ao começar/terminar o carregamento.
            LoadProgress(state.isLoading, state.progress, Modifier.align(Alignment.TopCenter))
            SuggestionsOverlay(
                visible = editing && query.isNotBlank() && suggestions.isNotEmpty(),
                query = query,
                items = suggestions,
                onOpen = { s -> navigate(s.url ?: AddressInput.toUrl(s.text)) },
                onFill = { fill.pending = it },
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
        DockArea(
            visible = !editing,
            state = state,
            tabCount = tabs.tabs.size,
            actions = dockActions(session, tabManager, scope, navigate, onOpenTabs, onOpenLibrary, onOpenSettings)
        )
    }
}

@Suppress("LongParameterList")
private fun dockActions(
    session: EngineSession,
    tabManager: TabManager,
    scope: CoroutineScope,
    navigate: (String) -> Unit,
    onOpenTabs: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenSettings: () -> Unit
) = DockActions(
    onBack = session::goBack,
    onForward = session::goForward,
    onHome = { navigate(UrlDisplay.HOME_URL) },
    onTabs = onOpenTabs,
    onNewTab = { scope.launch { openTab(tabManager, private = false) } },
    onNewPrivateTab = { scope.launch { openTab(tabManager, private = true) } },
    onLibrary = onOpenLibrary,
    onSettings = onOpenSettings
)

/** Doca some enquanto digita: o teclado e as sugestões ficam com o espaço. */
@Composable
private fun DockArea(visible: Boolean, state: EngineSessionState, tabCount: Int, actions: DockActions) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tweenMotion()) + fadeIn(tweenMotion()),
        exit = shrinkVertically(tweenMotion()) + fadeOut(tweenMotion(Motion.FAST))
    ) {
        BottomDock(state = state, tabCount = tabCount, actions = actions)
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

/** Foto da aba quando a página termina de carregar; a grade de abas mostra a última. */
@Composable
private fun CaptureWhenLoaded(session: EngineSession, tabManager: TabManager) {
    LaunchedEffect(session) {
        session.state
            .map { it.isLoading to it.url }
            .distinctUntilChanged()
            .filter { (loading, url) -> !loading && !UrlDisplay.isHome(url) }
            .collect {
                delay(THUMBNAIL_SETTLE_MS)
                tabManager.captureSelected()
            }
    }
}

@Composable
private fun SuggestionsOverlay(
    visible: Boolean,
    query: String,
    items: List<Suggestion>,
    onOpen: (Suggestion) -> Unit,
    onFill: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tweenMotion(Motion.FAST)) + expandVertically(tweenMotion(), expandFrom = Alignment.Top),
        exit = fadeOut(tweenMotion(Motion.FAST)) + shrinkVertically(tweenMotion(Motion.FAST)),
        modifier = modifier
    ) {
        SuggestionList(query = query, items = items, onOpen = onOpen, onFill = onFill)
    }
}

/** Fotografa a aba atual antes de sair dela: depois da troca ela não está mais na tela. */
private suspend fun openTab(tabManager: TabManager, private: Boolean) {
    withTimeoutOrNull(THUMBNAIL_BEFORE_SWITCH_MS) { tabManager.captureSelected() }
    tabManager.open(UrlDisplay.HOME_URL, private = private)
}

/**
 * Sugestões para [query], com debounce. Mantém a lista anterior enquanto a nova chega (sem
 * piscar) e zera quando a consulta fica vazia. Falha de rede = lista vazia, sem erro na tela.
 */
@Composable
private fun rememberSuggestions(source: SuggestionSource, query: String) =
    produceState(emptyList<Suggestion>(), source, query) {
        if (query.isBlank()) {
            value = emptyList()
            return@produceState
        }
        delay(SUGGEST_DEBOUNCE_MS)
        // runCatching também engole o cancelamento; o ensureActive abaixo o relança.
        val result = runCatching { source.suggest(query) }.getOrDefault(emptyList())
        // Consulta mais nova já em curso: não sobrescreve com resultado velho.
        ensureActive()
        value = result
    }
