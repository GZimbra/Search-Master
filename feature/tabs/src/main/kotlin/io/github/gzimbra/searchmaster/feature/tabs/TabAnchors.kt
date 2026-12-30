package io.github.gzimbra.searchmaster.feature.tabs

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.toSize

private const val FALLBACK_SCALE = 0.5f

internal class Launch(val rect: Rect, val color: Color)

/** Onde estão, na tela, a página, as miniaturas dos cards e os botões de nova aba. */
internal class TabAnchors {
    private val items = HashMap<String, LayoutCoordinates>()
    private var launch: Launch? = null

    /** Base das coordenadas: a camada em que a página voa. */
    var root: LayoutCoordinates? = null
    var page: LayoutCoordinates? = null

    operator fun set(key: String, coordinates: LayoutCoordinates) {
        items[key] = coordinates
    }

    fun forget(key: String) {
        items.remove(key)
    }

    /** A próxima aba cresce a partir de [key] (botão da cor [color]), não de um card. */
    fun launchFrom(key: String, color: Color) {
        launch = rectOf(key)?.let { Launch(it, color) }
    }

    fun takeLaunch(): Launch? = launch.also { launch = null }

    fun rectOf(key: String): Rect? = rectOf(items[key])

    fun pageRect(): Rect = rectOf(page) ?: Rect(Offset.Zero, root?.size?.toSize() ?: Size.Zero)

    /** Card fora da tela (grade rolada): a página recua para o centro. */
    fun fallbackRect(): Rect {
        val page = pageRect()
        val half = page.size * (FALLBACK_SCALE / 2)
        return Rect(
            page.center.x - half.width,
            page.center.y - half.height,
            page.center.x + half.width,
            page.center.y + half.height
        )
    }

    private fun rectOf(coordinates: LayoutCoordinates?): Rect? {
        val base = root?.takeIf { it.isAttached } ?: return null
        return coordinates?.takeIf { it.isAttached }?.let { base.localBoundingBoxOf(it, clipBounds = false) }
    }
}
