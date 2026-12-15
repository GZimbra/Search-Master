package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

@Immutable
data class BarBookmark(val title: String, val url: String)

/** Favoritos para a barra; implementado no app sobre o banco. */
interface BookmarksBarSource {
    /** Preferência "mostrar barra de favoritos". */
    val visible: StateFlow<Boolean>
    val items: Flow<List<BarBookmark>>

    fun isBookmarked(url: String): Flow<Boolean>

    suspend fun toggle(url: String, title: String)
}

private val ChipShape = RoundedCornerShape(percent = 50)
private val ChipMaxWidth = 150.dp

/**
 * Faixa rolável de favoritos sob a barra de endereço, adaptada ao toque: chips de 36 dp com
 * estrela no início para favoritar/desfavoritar a página atual.
 */
@Composable
internal fun BookmarksBar(
    items: List<BarBookmark>,
    currentBookmarked: Boolean,
    canBookmark: Boolean,
    onToggleCurrent: () -> Unit,
    onOpen: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.fillMaxWidth().height(44.dp).padding(start = 4.dp)
    ) {
        NeonIconButton(
            icon = if (currentBookmarked) NeonIcons.Star else NeonIcons.StarOutline,
            contentDescription = if (currentBookmarked) "Remover dos favoritos" else "Adicionar aos favoritos",
            onClick = onToggleCurrent,
            enabled = canBookmark,
            tint = if (currentBookmarked) NeonPalette.Red else NeonPalette.TextMid,
            size = 40.dp,
            iconSize = 20.dp
        )
        if (items.isEmpty()) {
            Text(
                "Toque na estrela para fixar a página aqui",
                style = MaterialTheme.typography.bodySmall,
                color = NeonPalette.TextLow,
                modifier = Modifier.padding(start = 4.dp)
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(start = 2.dp, end = 12.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(items, key = { it.url }) { BookmarkChip(it, onOpen) }
            }
        }
    }
}

@Composable
private fun BookmarkChip(item: BarBookmark, onOpen: (String) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .height(34.dp)
            .widthIn(max = ChipMaxWidth)
            .clip(ChipShape)
            .glass(ChipShape)
            .clickable { onOpen(item.url) }
            .padding(start = 6.dp, end = 12.dp)
    ) {
        Text(
            UrlDisplay.monogram(item.url),
            color = NeonPalette.Red,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .size(22.dp)
                .background(NeonPalette.Red.copy(alpha = 0.16f), CircleShape)
                .padding(top = 3.dp),
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.width(6.dp))
        Text(
            item.title.ifBlank { UrlDisplay.host(item.url) },
            style = MaterialTheme.typography.labelMedium,
            color = NeonPalette.TextHigh,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
