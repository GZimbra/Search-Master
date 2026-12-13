package io.github.gzimbra.searchmaster.engine.gecko

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.mozilla.geckoview.GeckoView

/**
 * Lê o último quadro composto da view (funciona com a view coberta por outra tela) e reduz no
 * Dispatchers.Default. Main thread obrigatória na chamada, exigência do GeckoView.
 */
internal suspend fun GeckoView.captureThumbnail(maxWidth: Int): ImageBitmap? {
    val full = suspendCancellableCoroutine { cont ->
        capturePixels().accept({ bitmap -> cont.resume(bitmap) }, { cont.resume(null) })
    }
    return full?.let { withContext(Dispatchers.Default) { downscale(it, maxWidth).asImageBitmap() } }
}

/** Reduz para [maxWidth] e troca para RGB_565: metade da memória, sem alpha (página é opaca). */
private fun downscale(full: Bitmap, maxWidth: Int): Bitmap {
    if (full.width <= 0 || full.height <= 0) return full
    val scale = minOf(1f, maxWidth.toFloat() / full.width)
    val w = (full.width * scale).toInt().coerceAtLeast(1)
    val h = (full.height * scale).toInt().coerceAtLeast(1)
    val scaled = Bitmap.createScaledBitmap(full, w, h, true)
    val compact = scaled.copy(Bitmap.Config.RGB_565, false) ?: scaled
    if (compact !== scaled) scaled.recycle()
    if (full !== scaled && full !== compact) full.recycle()
    return compact
}
