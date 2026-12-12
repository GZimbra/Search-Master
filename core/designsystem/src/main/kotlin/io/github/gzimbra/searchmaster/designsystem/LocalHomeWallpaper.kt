package io.github.gzimbra.searchmaster.designsystem

import androidx.compose.runtime.staticCompositionLocalOf
import io.github.gzimbra.searchmaster.common.HomeWallpaperStore

/** Store do fundo da página inicial, fornecido pelo app. null em previews/testes. */
val LocalHomeWallpaperStore = staticCompositionLocalOf<HomeWallpaperStore?> { null }
