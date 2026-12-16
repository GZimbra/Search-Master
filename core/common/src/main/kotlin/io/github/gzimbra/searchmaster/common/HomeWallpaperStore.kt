package io.github.gzimbra.searchmaster.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Imagem de fundo da página inicial. A imagem escolhida é copiada para o armazenamento interno
 * (a permissão de leitura do seletor de fotos é temporária), reduzida para o tamanho da tela e
 * regravada em JPEG: metadados EXIF (GPS, câmera) não são copiados.
 */
class HomeWallpaperStore(context: Context, private val io: CoroutineDispatcher) {
    private val appContext = context.applicationContext
    private val file = File(appContext.filesDir, "wallpaper/home.jpg")
    private val _wallpaper = MutableStateFlow(current())

    /** Arquivo atual ou null. Muda de identidade a cada troca (stamp), para invalidar cache de bitmap. */
    val wallpaper: StateFlow<Wallpaper?> = _wallpaper.asStateFlow()

    suspend fun import(uri: Uri): Result<Unit> = withContext(io) {
        runCatching {
            val bitmap = decodeScaled(uri)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "home.tmp")
            tmp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
            bitmap.recycle()
            check(tmp.renameTo(file)) { "falha ao gravar o fundo" }
            _wallpaper.value = current()
        }
    }

    suspend fun clear() = withContext(io) {
        file.delete()
        _wallpaper.value = null
    }

    private fun current(): Wallpaper? = file.takeIf { it.isFile }?.let { Wallpaper(it, it.lastModified()) }

    /** Lado maior da imagem final = lado maior da tela. Decodifica já reduzido: sem bitmap de 50 MP na memória. */
    private fun decodeScaled(uri: Uri): Bitmap {
        val metrics = appContext.resources.displayMetrics
        val maxSide = max(metrics.widthPixels, metrics.heightPixels)
        val resolver = appContext.contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
                val scale = targetScale(info.size.width, info.size.height, maxSide)
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1)
                )
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            requireNotNull(resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it, null, opts) }) {
                "imagem inválida"
            }
        }
    }

    private fun targetScale(width: Int, height: Int, maxSide: Int): Float =
        (maxSide.toFloat() / max(width, height)).coerceAtMost(1f)

    data class Wallpaper(val file: File, val stamp: Long)

    private companion object {
        const val JPEG_QUALITY = 88
    }
}
