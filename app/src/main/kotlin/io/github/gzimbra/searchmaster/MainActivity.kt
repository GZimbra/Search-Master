package io.github.gzimbra.searchmaster

import android.app.role.RoleManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.RequiresApi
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.LocalHomeWallpaperStore
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.SearchMasterTheme
import io.github.gzimbra.searchmaster.designsystem.motion
import io.github.gzimbra.searchmaster.designsystem.springMotion
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.DocumentFormats
import io.github.gzimbra.searchmaster.engine.LocalBrowserEngine
import io.github.gzimbra.searchmaster.feature.browser.BrowserScreen
import io.github.gzimbra.searchmaster.feature.library.DownloadsUi
import io.github.gzimbra.searchmaster.feature.library.LibraryScreen
import io.github.gzimbra.searchmaster.feature.library.LibraryTab
import io.github.gzimbra.searchmaster.feature.settings.SettingsScreen
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import io.github.gzimbra.searchmaster.feature.tabs.TabsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private enum class Overlay { None, Tabs, Settings, Library }

/** Grade "afasta" da página ao abrir e "mergulha" na aba ao escolher: escala > 1 nas duas pontas. */
private const val TABS_ZOOM = 1.08f
private const val TABS_ENTER_MS = 260
private const val TABS_EXIT_MS = 220

/** Tempo máximo segurando a grade até a aba escolhida pintar o primeiro quadro. */
private const val FIRST_PAINT_TIMEOUT_MS = 300L

/**
 * Tipos que o seletor "Abrir arquivo" oferece. O motor exibe PDF (pdf.js), HTML, texto e mídia;
 * Word, PowerPoint, ODT e Markdown vão para o visualizador local. octet-stream: .md sem tipo.
 */
private val OPENABLE_TYPES = DocumentFormats.openableMimeTypes.toTypedArray() + arrayOf(
    "application/octet-stream",
    "application/pdf",
    "text/html",
    "application/xhtml+xml",
    "text/plain",
    "image/*",
    "video/*",
    "audio/*"
)

class MainActivity : ComponentActivity() {
    private val app get() = application as SearchMasterApplication

    /** Pede para fechar abas/configurações: chegou aba nova (link externo, arquivo, popup). */
    private val showBrowser = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private lateinit var host: AppEngineHost

    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) openIncoming(Intent(Intent.ACTION_VIEW, uri).addFlags(PERSISTABLE_READ))
    }

    /** O pedido de papel do sistema só mostra o diálogo quando aberto "para resultado". */
    private val roleRequest = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        // Ícones claros nas barras do sistema: o app é sempre escuro.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        app.theme // carrega o tema salvo antes de compor
        val engine = app.engine
        val tabManager = app.tabManager
        host = AppEngineHost(this, tabManager, lifecycleScope, app.downloadCenter, DocumentViewer(applicationContext)) {
            showBrowser.tryEmit(Unit)
        }
        engine.host = host
        // Recriação (rotação etc.) devolve o mesmo intent: só trata na primeira vez.
        if (savedInstanceState == null) openIncoming(intent)
        if (tabManager.state.value.tabs.isEmpty()) tabManager.open(UrlDisplay.HOME_URL)

        setContent {
            SearchMasterTheme {
                CompositionLocalProvider(
                    LocalBrowserEngine provides engine,
                    LocalHomeWallpaperStore provides app.wallpaperStore
                ) {
                    Box(Modifier.fillMaxSize().background(NeonPalette.Void).safeDrawingPadding()) {
                        AppContent(
                            app = app,
                            tabManager = tabManager,
                            showBrowser = showBrowser,
                            actions = AppActions(
                                onOpenFile = ::launchOpenFile,
                                onMakeDefaultBrowser = ::requestDefaultBrowser,
                                downloads = downloadsUi(),
                                onOpenSecurityPanel = ::openSecurityPanel
                            )
                        )
                        ExtensionDialogs(host)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openIncoming(intent)
    }

    override fun onDestroy() {
        if (app.engine.host === host) app.engine.host = null
        super.onDestroy()
    }

    /** Link, PDF, HTML ou documento vindo de outro app (ou do seletor): abre numa aba nova e mostra. */
    private fun openIncoming(intent: Intent?) {
        IncomingIntents.documentFor(this, intent)?.let {
            openDocument(it)
            return
        }
        val url = IncomingIntents.urlFor(this, intent) ?: return
        app.tabManager.open(url)
        showBrowser.tryEmit(Unit)
    }

    private fun openDocument(uri: Uri) {
        val viewer = DocumentViewer(applicationContext)
        lifecycleScope.launch {
            val url = runCatching { withContext(Dispatchers.IO) { viewer.render(uri, null) } }.getOrElse { e ->
                val text = "Não foi possível abrir o documento: ${e.message.orEmpty()}"
                Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show()
                return@launch
            }
            app.tabManager.open(url)
            showBrowser.tryEmit(Unit)
        }
    }

    /** Painel de segurança numa aba, apontado para o site atual. Reaproveita a aba do painel se já existir. */
    private fun openSecurityPanel() {
        val tabs = app.tabManager
        val pageUrl = tabs.state.value.selected?.session?.state?.value?.url.orEmpty()
        lifecycleScope.launch {
            val url = app.engine.securityPanelUrl(pageUrl)
            if (url == null) {
                val text = "O painel de segurança não carregou. Feche e abra o navegador."
                Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show()
                return@launch
            }
            val old = tabs.state.value.tabs.filter { UrlDisplay.isPanel(it.session.state.value.url) }
            old.forEach { tabs.close(it.id) }
            tabs.open(url)
            showBrowser.tryEmit(Unit)
        }
    }

    /** Ações da aba Downloads da biblioteca. */
    private fun downloadsUi(): DownloadsUi {
        val center = app.downloadCenter
        return DownloadsUi(
            repo = app.downloads,
            onOpen = { item ->
                lifecycleScope.launch {
                    val uri = Uri.parse(item.fileUri)
                    if (item.fileUri.isEmpty() || !center.exists(uri)) {
                        val text = "${item.fileName} não está mais em Downloads (foi apagado ou movido)"
                        Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show()
                    } else {
                        host.openSaved(uri, item.fileName, item.mimeType)
                    }
                }
            },
            onCancel = center::cancel,
            onRemove = center::remove,
            onClearFinished = center::clearFinished,
            onRetry = { url ->
                app.tabManager.open(url)
                showBrowser.tryEmit(Unit)
            }
        )
    }

    private fun launchOpenFile() {
        try {
            openFile.launch(OPENABLE_TYPES)
        } catch (_: ActivityNotFoundException) {
            // Sem seletor de documentos (aparelho muito restrito): nada a fazer.
        }
    }

    /**
     * Android 10+: pede o papel de navegador padrão (diálogo do sistema). Antes disso, ou se o
     * papel já é nosso, abre a tela de apps padrão. PDF/HTML: o sistema pergunta na primeira
     * abertura; escolher Search Master e "Sempre".
     */
    private fun requestDefaultBrowser() {
        val roleIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) browserRoleIntent() else null
        try {
            if (roleIntent != null) {
                roleRequest.launch(roleIntent)
            } else {
                startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
        } catch (_: ActivityNotFoundException) {
            val details = Uri.fromParts("package", packageName, null)
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, details))
        }
    }

    /** Pedido do papel de navegador; null se o sistema não oferece ou já é nosso. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun browserRoleIntent(): Intent? {
        val roles = getSystemService(RoleManager::class.java) ?: return null
        val available = roles.isRoleAvailable(RoleManager.ROLE_BROWSER) && !roles.isRoleHeld(RoleManager.ROLE_BROWSER)
        return if (available) roles.createRequestRoleIntent(RoleManager.ROLE_BROWSER) else null
    }

    private companion object {
        const val PERSISTABLE_READ =
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
    }
}

/** Ações do app que precisam da Activity. */
private class AppActions(
    val onOpenFile: () -> Unit,
    val onMakeDefaultBrowser: () -> Unit,
    val downloads: DownloadsUi,
    val onOpenSecurityPanel: () -> Unit
)

/**
 * O navegador fica sempre composto; abas e configurações sobem por cima. Assim a GeckoView
 * (SurfaceView) não é destruída e religada a cada troca de tela, e a transição não depende de
 * animar a superfície do motor, que ignora alpha/escala do Compose.
 */
@Composable
private fun AppContent(
    app: SearchMasterApplication,
    tabManager: TabManager,
    showBrowser: SharedFlow<Unit>,
    actions: AppActions
) {
    var overlay by rememberSaveable { mutableStateOf(Overlay.None) }
    var libraryTab by rememberSaveable { mutableStateOf(LibraryTab.Bookmarks) }
    val openLibrary: (LibraryTab) -> Unit = { tab ->
        libraryTab = tab
        overlay = Overlay.Library
    }
    val dismiss = { overlay = Overlay.None }
    LaunchedEffect(showBrowser) { showBrowser.collect { overlay = Overlay.None } }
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
        onOpenLibrary = { openLibrary(LibraryTab.Bookmarks) },
        onOpenDownloads = { openLibrary(LibraryTab.Downloads) },
        onOpenFile = actions.onOpenFile,
        onOpenSecurityPanel = actions.onOpenSecurityPanel,
        suggestionSource = app.suggestions,
        bookmarksBar = app.bookmarksBar,
        quickLinks = app.quickLinks
    )
    DownloadProgressChip(
        downloads = app.downloads,
        visible = overlay == Overlay.None,
        onClick = { openLibrary(LibraryTab.Downloads) }
    )
    TabsOverlay(visible = overlay == Overlay.Tabs, tabManager = tabManager, onDismiss = dismiss)
    SlideOverlay(visible = overlay == Overlay.Settings) {
        SettingsScreen(
            versionName = BuildConfig.VERSION_NAME,
            deps = app.settingsDeps,
            onOpenUrl = openInCurrentTab,
            onOpenLibrary = { openLibrary(LibraryTab.Bookmarks) },
            onMakeDefaultBrowser = actions.onMakeDefaultBrowser,
            onBack = dismiss
        )
    }
    SlideOverlay(visible = overlay == Overlay.Library) {
        LibraryScreen(
            bookmarks = app.bookmarks,
            history = app.history,
            downloads = actions.downloads,
            onOpen = openInCurrentTab,
            onBack = dismiss,
            initialTab = libraryTab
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
        enter = fadeIn(tweenMotion(TABS_ENTER_MS, LinearOutSlowInEasing)) +
            scaleIn(tweenMotion(TABS_ENTER_MS, FastOutSlowInEasing), initialScale = TABS_ZOOM),
        exit = fadeOut(tweenMotion(TABS_EXIT_MS, FastOutLinearInEasing)) +
            scaleOut(tweenMotion(TABS_EXIT_MS, FastOutSlowInEasing), targetScale = TABS_ZOOM)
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
        enter = slideInHorizontally(springMotion()) { it } + fadeIn(tweenMotion()),
        exit = slideOutHorizontally(tweenMotion()) { it } + fadeOut(tweenMotion(Motion.FAST))
    ) { content() }
}
