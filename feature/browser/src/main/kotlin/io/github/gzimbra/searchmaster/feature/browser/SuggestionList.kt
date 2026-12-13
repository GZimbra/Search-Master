package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass

private val ListShape = RoundedCornerShape(22.dp)
private const val PANEL_ALPHA = 0.97f

/**
 * Lista de sugestões sob a barra. Fundo quase opaco: a página atrás (SurfaceView) não pode ser
 * desfocada, então o contraste vem do painel. Toque na linha abre; a seta joga o texto na barra
 * para continuar refinando, como no Chrome.
 */
@Composable
internal fun SuggestionList(
    query: String,
    items: List<Suggestion>,
    onOpen: (Suggestion) -> Unit,
    onFill: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .heightIn(max = 420.dp)
            .clip(ListShape)
            .background(NeonPalette.Panel.copy(alpha = PANEL_ALPHA), ListShape)
            .glass(ListShape)
    ) {
        items(items, key = { (it.url ?: "q:") + it.text }) { s ->
            SuggestionRow(query, s, onOpen, onFill, Modifier.animateItem())
        }
    }
}

@Composable
private fun SuggestionRow(
    query: String,
    suggestion: Suggestion,
    onOpen: (Suggestion) -> Unit,
    onFill: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isHistory = suggestion.url != null
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = NeonPalette.Red),
                role = Role.Button
            ) { onOpen(suggestion) }
            .padding(start = 18.dp, end = 4.dp)
            .heightIn(min = 52.dp)
    ) {
        Icon(
            if (isHistory) NeonIcons.History else NeonIcons.Search,
            null,
            tint = if (isHistory) NeonPalette.TextMid else NeonPalette.Red,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
            Text(
                highlight(suggestion.text, query),
                style = MaterialTheme.typography.bodyLarge,
                color = NeonPalette.TextHigh,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (suggestion.url != null) {
                Text(
                    UrlDisplay.host(suggestion.url),
                    style = MaterialTheme.typography.bodySmall,
                    color = NeonPalette.TextLow,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        val fillText = if (isHistory) suggestion.url.orEmpty() else suggestion.text
        NeonIconButton(
            NeonIcons.FillArrow,
            "Completar com: $fillText",
            { onFill(fillText) },
            tint = NeonPalette.TextMid,
            size = 44.dp,
            iconSize = 18.dp
        )
    }
}

/** Parte já digitada em peso normal e cinza; o que a sugestão acrescenta em negrito branco. */
private fun highlight(text: String, query: String): AnnotatedString = buildAnnotatedString {
    val q = query.trim()
    if (q.isNotEmpty() && text.startsWith(q, ignoreCase = true)) {
        withStyle(SpanStyle(color = NeonPalette.TextMid)) { append(text.substring(0, q.length)) }
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(text.substring(q.length)) }
    } else {
        append(text)
    }
}
