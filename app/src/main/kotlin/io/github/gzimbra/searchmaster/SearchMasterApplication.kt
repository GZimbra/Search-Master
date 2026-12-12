package io.github.gzimbra.searchmaster

import android.app.Application
import io.github.gzimbra.searchmaster.common.HomeWallpaperStore
import io.github.gzimbra.searchmaster.engine.BrowserEngine
import io.github.gzimbra.searchmaster.engine.gecko.GeckoBrowserEngine
import io.github.gzimbra.searchmaster.feature.tabs.TabManager
import kotlinx.coroutines.Dispatchers

/**
 * Wiring manual na Fase 1; Hilt entra na Fase 2 junto com database/datastore.
 * Nada aqui cria o GeckoRuntime: os processos de conteúdo do Gecko também executam onCreate.
 */
class SearchMasterApplication : Application() {
    val engine: BrowserEngine by lazy { GeckoBrowserEngine(this) }

    /** Sobrevive à recriação da Activity; sessões do Gecko não podem vazar a cada rotação. */
    val tabManager: TabManager by lazy { TabManager(engine) }

    val wallpaperStore: HomeWallpaperStore by lazy { HomeWallpaperStore(this, Dispatchers.IO) }
}
