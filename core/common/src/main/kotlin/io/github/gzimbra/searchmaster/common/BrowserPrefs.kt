package io.github.gzimbra.searchmaster.common

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Preferências simples do navegador (SharedPreferences), observáveis pela UI. */
class BrowserPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private val _showBookmarksBar = MutableStateFlow(prefs.getBoolean(KEY_BAR, true))

    /** Barra de favoritos abaixo da barra de endereço. Ligada por padrão. */
    val showBookmarksBar: StateFlow<Boolean> = _showBookmarksBar.asStateFlow()

    fun setShowBookmarksBar(show: Boolean) {
        prefs.edit().putBoolean(KEY_BAR, show).apply()
        _showBookmarksBar.value = show
    }

    private companion object {
        const val PREFS = "browser"
        const val KEY_BAR = "bookmarks_bar"
    }
}
