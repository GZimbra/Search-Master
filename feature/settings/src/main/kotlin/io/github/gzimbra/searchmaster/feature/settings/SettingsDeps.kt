package io.github.gzimbra.searchmaster.feature.settings

import io.github.gzimbra.searchmaster.common.BrowserPrefs
import io.github.gzimbra.searchmaster.data.BookmarkRepository
import io.github.gzimbra.searchmaster.data.ChromeImporter
import io.github.gzimbra.searchmaster.data.GoogleAccountStore
import io.github.gzimbra.searchmaster.data.HistoryRepository
import io.github.gzimbra.searchmaster.data.LoginRepository

/** O que a tela de configurações precisa do app. Montado em SearchMasterApplication. */
class SettingsDeps(
    val importer: ChromeImporter,
    val bookmarks: BookmarkRepository,
    val history: HistoryRepository,
    val logins: LoginRepository,
    val account: GoogleAccountStore,
    val prefs: BrowserPrefs
)
