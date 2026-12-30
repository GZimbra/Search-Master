package io.github.gzimbra.searchmaster.feature.browser

import android.graphics.BitmapFactory
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.common.HomeWallpaperStore
import io.github.gzimbra.searchmaster.designsystem.AuroraBackground
import io.github.gzimbra.searchmaster.designsystem.LocalHomeWallpaperStore
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SCRIM_TOP = 0.35f
private const val SCRIM_BOTTOM = 0.7f

/** Fundo da página inicial: imagem escolhida pelo usuário (com véu escuro para leitura) ou a aurora padrão. */
@Composable
internal fun HomeBackground(bitmap: ImageBitmap?, modifier: Modifier = Modifier) {
    Crossfade(targetState = bitmap, animationSpec = tweenMotion(Motion.SLOW), label = "home-bg", modifier = modifier) {
        if (it == null) {
            AuroraBackground(Modifier.fillMaxSize())
        } else {
            Box(Modifier.fillMaxSize()) {
                Image(
                    it,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(
                                NeonPalette.Void.copy(alpha = SCRIM_TOP),
                                NeonPalette.Void.copy(alpha = SCRIM_BOTTOM)
                            )
                        )
                    )
                )
            }
        }
    }
}

/** Decodificada uma vez para todas as abas: aba nova já nasce com o fundo certo. */
@Composable
internal fun rememberHomeWallpaper(): ImageBitmap? = LocalHomeWallpaperStore.current?.let {
    rememberWallpaperBitmap(it)
}

@Composable
private fun rememberWallpaperBitmap(store: HomeWallpaperStore): ImageBitmap? {
    val wallpaper by store.wallpaper.collectAsStateWithLifecycle()
    val result by produceState<ImageBitmap?>(null, wallpaper) {
        value = wallpaper?.let { w ->
            withContext(Dispatchers.IO) { BitmapFactory.decodeFile(w.file.path)?.asImageBitmap() }
        }
    }
    return result
}
