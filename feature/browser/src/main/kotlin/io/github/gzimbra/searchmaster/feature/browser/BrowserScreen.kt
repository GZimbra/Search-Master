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
import io.github.gzimbra.searchmaster.engine.chromeSnapshot
import io.github.gzimbra.searchmaster.engine.chromeState
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Espera entre teclas antes de consultar: digitação rápida gera uma requisição, não uma por letra. */
private const val SUGGEST_DEBOUNCE_MS = 150L

@Composable
fun BrowserScreen(
    tabManager: TabManager,
    onOpenTabs: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenFile: () -> Unit,
    onOpenSecurityPanel: () -> Unit,
    suggestionSource: SuggestionSource,
    bookmarksBar: BookmarksBarSource,
    quickLinks: QuickLinksStore,
    modifier: Modifier = Modifier
) {
    val engine = LocalBrowserEngine.current
    val tabs by tabManager.state.collectAsStateWithLifecycle()
    val tab = tabs.selected ?: return
    val session = tab.session
    // Sem o progresso: barra, doca e página inicial não recompõem a cada passo do carregamento.
    val chrome = remember(session) { session.chromeState() }
    val state by chrome.collectAsStateWithLifecycle(session.chromeSnapshot())
    var editing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val fill = remember { AddressFill() }
    val scope = rememberCoroutineScope()
    val suggestions by rememberSuggestions(suggestionSource, if (editing) query else "")

    val marks = rememberBookmarks(bookmarksBar, state, tab.isPrivate)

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
            fill = fill,
            onOpenSecurity = onOpenSecurityPanel
        )
        BarArea(visible = marks.showBar && !editing, marks = marks, onOpen = navigate)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            engine.viewRenderer.Render(session, Modifier.fillMaxSize())
            // Por aba: trocar de aba não dispara o fade da página inicial de uma aba para a outra.
            key(tab.id) {
                HomeOverlay(UrlDisplay.isHome(state.url), tab.isPrivate, quickLinks, onOpen = navigate)
            }
            // Sobre a página, sem ocupar altura: o conteúdo não pula ao começar/terminar o carregamento.
            SessionLoadProgress(session, Modifier.align(Alignment.TopCenter))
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
            actions = dockActions(
                session, tabManager, scope, navigate, marks, onOpenTabs, onOpenLibrary, onOpenDownloads, onOpenFile,
                onOpenSettings,
                onOpenSecurityPanel,
                onAddToHome = addToHome(quickLinks, state, tab.isPrivate)
            )
        )
    }
}

/** "Adicionar à página inicial": só para página web que ainda não é atalho. */
@Composable
private fun addToHome(store: QuickLinksStore, state: EngineSessionState, isPrivate: Boolean): (() -> Unit)? {
    val links by store.links.collectAsStateWithLifecycle()
    val url = state.url
    val web = url.startsWith("https://") || url.startsWith("http://")
    val blocked = links.size >= QuickLinksStore.MAX_LINKS || links.any { it.url == url }
    if (isPrivate || !web || blocked) return null
    val title = state.title
    return { store.add(title.ifBlank { UrlDisplay.host(url) }.take(MAX_QUICK_LABEL), url) }
}

private const val MAX_QUICK_LABEL = 24

@Suppress("LongParameterList")
private fun dockActions(
    session: EngineSession,
    tabManager: TabManager,
    scope: CoroutineScope,
    navigate: (String) -> Unit,
    marks: BookmarksUi,
    onOpenTabs: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenFile: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSecurityPanel: () -> Unit,
    onAddToHome: (() -> Unit)?
) = DockActions(
    onBack = session::goBack,
    onForward = session::goForward,
    onHome = { navigate(UrlDisplay.HOME_URL) },
    onTabs = onOpenTabs,
    onNewTab = { openTab(tabManager, scope, private = false) },
    onNewPrivateTab = { openTab(tabManager, scope, private = true) },
    onLibrary = onOpenLibrary,
    onDownloads = onOpenDownloads,
    onOpenFile = onOpenFile,
    onToggleBookmark = marks.toggle.takeIf { marks.canBookmark },
    bookmarked = marks.bookmarked,
    onAddToHome = onAddToHome,
    onSettings = onOpenSettings,
    onSecurityPanel = onOpenSecurityPanel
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
private fun HomeOverlay(visible: Boolean, isPrivate: Boolean, quickLinks: QuickLinksStore, onOpen: (String) -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tweenMotion(Motion.SLOW)),
        exit = fadeOut(tweenMotion(Motion.MEDIUM))
    ) {
        HomePage(onOpen = onOpen, isPrivate = isPrivate, quickLinks = quickLinks)
    }
}

/** Só este trecho observa o progresso; o resto da tela fica parado durante o carregamento. */
@Composable
private fun SessionLoadProgress(session: EngineSession, modifier: Modifier = Modifier) {
    val state by session.state.collectAsStateWithLifecycle()
    LoadProgress(state.isLoading, state.progress, modifier)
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

/**
 * Abre a aba na hora. A foto da aba atual é pedida antes da troca (o pedido de pixels sai no
 * mesmo quadro, com a página ainda ligada à view) mas não segura a abertura: antes esperava até
 * 250 ms, e o toque em "Nova aba" parecia travado.
 */
private fun openTab(tabManager: TabManager, scope: CoroutineScope, private: Boolean) {
    scope.launch(start = CoroutineStart.UNDISPATCHED) { tabManager.captureSelected() }
    tabManager.open(UrlDisplay.HOME_URL, private = private)
}

/** Barra de favoritos: some enquanto digita, como a doca. */
@Composable
private fun BarArea(visible: Boolean, marks: BookmarksUi, onOpen: (String) -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tweenMotion(Motion.FAST)) + fadeIn(tweenMotion(Motion.FAST)),
        exit = shrinkVertically(tweenMotion(Motion.FAST)) + fadeOut(tweenMotion(Motion.FAST))
    ) {
        BookmarksBar(
            folders = marks.folders,
            items = marks.items,
            currentBookmarked = marks.bookmarked,
            canBookmark = marks.canBookmark,
            onToggleCurrent = marks.toggle,
            onOpen = onOpen,
            actions = marks.actions
        )
    }
}

/** Estado de favoritos da página atual para a barra e o menu. */
private class BookmarksUi(
    val showBar: Boolean,
    val items: List<BarBookmark>,
    val folders: List<BarFolder>,
    val bookmarked: Boolean,
    val canBookmark: Boolean,
    val actions: BookmarkFolderActions,
    val toggle: () -> Unit
)

@Composable
private fun rememberBookmarks(source: BookmarksBarSource, state: EngineSessionState, isPrivate: Boolean): BookmarksUi {
    val scope = rememberCoroutineScope()
    val showBar by source.visible.collectAsStateWithLifecycle()
    val items by source.items.collectAsStateWithLifecycle(emptyList())
    val folders by source.folders.collectAsStateWithLifecycle(emptyList())
    val actions = remember(source, scope) { BookmarkFolderActions(source, scope) }
    val url = state.url
    val bookmarked by remember(url) { source.isBookmarked(url) }.collectAsStateWithLifecycle(false)
    // Aba privada não deixa rastro: não favorita (a barra ainda abre os favoritos existentes).
    val canBookmark = !isPrivate && !UrlDisplay.isHome(url)
    val title = state.title
    return BookmarksUi(showBar, items, folders, bookmarked, canBookmark, actions) {
        scope.launch { source.toggle(url, title) }
    }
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
