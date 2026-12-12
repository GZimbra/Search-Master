package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.gzimbra.searchmaster.common.UrlDisplay
import io.github.gzimbra.searchmaster.designsystem.MonoLabel
import io.github.gzimbra.searchmaster.designsystem.Motion
import io.github.gzimbra.searchmaster.designsystem.NeonIconButton
import io.github.gzimbra.searchmaster.designsystem.NeonIcons
import io.github.gzimbra.searchmaster.designsystem.NeonPalette
import io.github.gzimbra.searchmaster.designsystem.glass
import io.github.gzimbra.searchmaster.designsystem.motion
import io.github.gzimbra.searchmaster.designsystem.neonBorder
import io.github.gzimbra.searchmaster.designsystem.rememberLoopPhase
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.EngineSessionState

private val CapsuleShape = RoundedCornerShape(percent = 50)
private const val BORDER_PERIOD_MS = 2_400
private const val IDLE_BORDER_ALPHA = 0.35f

/**
 * Cápsula de endereço. Em repouso mostra só o host (nunca corta no meio); ao focar troca para a
 * URL completa já selecionada, para digitar por cima ou ajustar.
 */
@Composable
internal fun AddressBar(
    state: EngineSessionState,
    isPrivate: Boolean,
    onSubmit: (String) -> Unit,
    onReloadOrStop: () -> Unit,
    onEditingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue(UrlDisplay.host(state.url))) }
    val dismissInput = rememberInputDismisser()
    val setFocused: (Boolean) -> Unit = {
        if (it != focused) {
            focused = it
            onEditingChange(it)
        }
    }

    LaunchedEffect(focused) { field = fieldFor(state.url, focused) }
    // Qualquer navegação (Enter, link, voltar) encerra a edição. Não depende do callback de foco,
    // que pode não chegar quando a GeckoView puxa o foco ao começar a carregar.
    LaunchedEffect(state.url) {
        if (focused) {
            dismissInput()
            setFocused(false)
        }
        field = TextFieldValue(UrlDisplay.host(state.url))
    }

    val borderPhase by rememberLoopPhase(BORDER_PERIOD_MS, "address-border", enabled = focused || state.isLoading)
    val borderAlpha by animateFloatAsState(
        if (focused || state.isLoading) 1f else IDLE_BORDER_ALPHA,
        tweenMotion(Motion.MEDIUM),
        label = "border"
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .height(52.dp)
            .glass(CapsuleShape)
            .neonBorder(CapsuleShape, phase = { borderPhase }, alpha = { borderAlpha })
            .padding(start = 16.dp, end = 4.dp)
    ) {
        SecurityBadge(state = state, editing = focused)
        Spacer(Modifier.width(10.dp))
        if (isPrivate && !focused) PrivateChip()
        AddressField(
            value = field,
            onValueChange = { field = it },
            onSubmit = {
                dismissInput()
                setFocused(false)
                onSubmit(field.text)
            },
            onFocusChange = setFocused,
            modifier = Modifier.weight(1f)
        )
        TrailingAction(
            focused = focused,
            hasText = field.text.isNotEmpty(),
            isLoading = state.isLoading,
            onClear = { field = TextFieldValue("") },
            onReloadOrStop = onReloadOrStop
        )
    }
}

/** Editando: URL completa toda selecionada. Em repouso: só o host. */
private fun fieldFor(url: String, editing: Boolean): TextFieldValue {
    if (!editing) return TextFieldValue(UrlDisplay.host(url))
    val full = if (UrlDisplay.isHome(url)) "" else url
    return TextFieldValue(full, TextRange(0, full.length))
}

@Composable
private fun AddressField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    onSubmit: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier, contentAlignment = Alignment.CenterStart) {
        if (value.text.isEmpty()) {
            Text(
                "Pesquise ou digite um endereço",
                color = NeonPalette.TextLow,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = NeonPalette.TextHigh),
            cursorBrush = SolidColor(NeonPalette.Cyan),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onSubmit() }),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "Barra de endereço" }
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
}

@Composable
private fun SecurityBadge(state: EngineSessionState, editing: Boolean) {
    val (icon, tint, label) = when {
        editing || UrlDisplay.isHome(state.url) -> Triple(NeonIcons.Search, NeonPalette.Cyan, "Pesquisa")
        state.isSecure -> Triple(NeonIcons.Lock, NeonPalette.Lime, "Conexão segura")
        else -> Triple(NeonIcons.Globe, NeonPalette.Amber, "Conexão não segura")
    }
    Crossfade(targetState = icon to tint, animationSpec = tweenMotion(Motion.FAST), label = "security") { (i, t) ->
        Icon(i, label, tint = t, modifier = Modifier.size(18.dp))
    }
}

@Composable
private fun PrivateChip() {
    Text(
        "PRIV",
        style = MonoLabel,
        color = NeonPalette.Magenta,
        modifier = Modifier
            .padding(end = 8.dp)
            .neonBorder(RoundedCornerShape(6.dp), width = 1.dp)
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun TrailingAction(
    focused: Boolean,
    hasText: Boolean,
    isLoading: Boolean,
    onClear: () -> Unit,
    onReloadOrStop: () -> Unit
) {
    val action: Triple<ImageVector, String, () -> Unit>? = when {
        focused && hasText -> Triple(NeonIcons.Close, "Limpar", onClear)
        focused -> null
        isLoading -> Triple(NeonIcons.Close, "Parar", onReloadOrStop)
        else -> Triple(NeonIcons.Reload, "Recarregar", onReloadOrStop)
    }
    val fade = tweenMotion<Float>(Motion.FAST)
    val pop = motion<Float>(Motion.bouncy())
    AnimatedContent(
        targetState = action,
        transitionSpec = { (fadeIn(fade) + scaleIn(pop)) togetherWith (fadeOut(fade) + scaleOut(fade)) },
        contentKey = { it?.second },
        label = "trailing"
    ) { a ->
        if (a == null) {
            Spacer(Modifier.size(12.dp))
        } else {
            NeonIconButton(a.first, a.second, a.third, tint = NeonPalette.TextMid, size = 44.dp, iconSize = 20.dp)
        }
    }
}
