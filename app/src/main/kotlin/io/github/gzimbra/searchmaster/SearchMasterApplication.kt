package io.github.gzimbra.searchmaster

import android.app.Application
import io.github.gzimbra.searchmaster.common.BrowserPrefs
import io.github.gzimbra.searchmaster.common.HomeWallpaperStore
import io.github.gzimbra.searchmaster.data.BookmarkRepository
import io.github.gzimbra.searchmaster.data.ChromeImporter
import io.github.gzimbra.searchmaster.data.DownloadRepository
import io.github.gzimbra.searchmaster.data.GoogleAccountStore
import io.github.gzimbra.searchmaster.data.HistoryRepository
import io.github.gzimbra.searchmaster.data.LoginCipher
import io.github.gzimbra.searchmaster.data.LoginRepository
import io.github.gzimbra.searchmaster.data.SearchMasterDatabase
import io.github.gzimbra.searchmaster.designsystem.ThemeStore
import io.github.gzimbra.searchmaster.engine.BrowserEngine
import io.github.gzimbra.searchmaster.engine.gecko.GeckoBrowserEngine
import io.github.gzimbra.searchmaster.feature.browser.GoogleSuggestions
import io.github.gzimbra.searchmaster.feature.browser.QuickLinksStore
import io.github.gzimbra.searchmaster.feature.settings.SettingsDeps
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope

/**
 * Wiring manual; Hilt entra quando houver mais grafos. Tudo preguiçoso: os processos de conteúdo
 * do Gecko também executam onCreate e não podem abrir banco nem criar GeckoRuntime.
 */
class SearchMasterApplication : Application() {
    private val database by lazy { SearchMasterDatabase.create(this) }
    val bookmarks by lazy {
        BookmarkRepository(database.bookmarks(), database.bookmarkFolders(), database.bookmarkFolderOps())
    }
    val history by lazy { HistoryRepository(database.history()) }
    val downloads by lazy { DownloadRepository(database.downloads()) }

    /** Downloads vivem no escopo do app: sobrevivem à Activity. */
    val downloadCenter by lazy { DownloadCenter(contentResolver, downloads, DownloadSaver(this)) }
    private val logins by lazy { LoginRepository(database.logins(), LoginCipher()) }

    val engine: BrowserEngine by lazy {
        GeckoBrowserEngine(this, logins, AppPanelData(bookmarks, history, logins, downloads))
    }

    /** Sobrevive à recriação da Activity; sessões do Gecko não podem vazar a cada rotação. */
    val tabManager: TabManager by lazy { TabManager(engine).also { HistoryRecorder(it, history, MainScope()).start() } }

    val settingsDeps by lazy {
        SettingsDeps(
            importer = ChromeImporter(database, bookmarks, history, logins),
            bookmarks = bookmarks,
            history = history,
            logins = logins,
            account = GoogleAccountStore(this),
            prefs = prefs,
            theme = theme
        )
    }

    val suggestions by lazy {
        suggestionSource(GoogleSuggestions(language = { Locale.getDefault().toLanguageTag() }), history)
    }

    val prefs by lazy { BrowserPrefs(this) }

    /** Tema do usuário; carregado antes da primeira tela (MainActivity). */
    val theme by lazy { ThemeStore(this) }

    val quickLinks by lazy { QuickLinksStore(this) }

    val bookmarksBar by lazy { bookmarksBarSource(bookmarks, prefs) }

    val wallpaperStore: HomeWallpaperStore by lazy { HomeWallpaperStore(this, Dispatchers.IO) }
}
