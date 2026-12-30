package io.github.gzimbra.searchmaster.feature.browser

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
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
import io.github.gzimbra.searchmaster.designsystem.rememberBorderPhase
import io.github.gzimbra.searchmaster.designsystem.rememberLoopPhase
import io.github.gzimbra.searchmaster.designsystem.springMotion
import io.github.gzimbra.searchmaster.designsystem.tweenMotion
import io.github.gzimbra.searchmaster.engine.EngineSessionState

private val CapsuleShape = RoundedCornerShape(percent = 50)

/** Canal para colocar texto na barra de fora dela (seta "completar" das sugestões). */
@Stable
internal class AddressFill {
    var pending by mutableStateOf<String?>(null)

    /** Texto pendente pronto para a barra, cursor no fim; termo de busca ganha espaço para continuar. */
    fun take(): TextFieldValue? {
        val text = pending ?: return null
        pending = null
        val value = if (text.startsWith("http")) text else "$text "
        return TextFieldValue(value, TextRange(value.length))
    }
}

private const val BORDER_PERIOD_MS = 2_400
private const val IDLE_BORDER_ALPHA = 0.35f

/**
 * Cápsula de endereço. Em repouso mostra só o host (nunca corta no meio); ao focar troca para a
 * URL completa já selecionada, para digitar por cima ou ajustar.
 */
@Composable
internal fun AddressBar(
    dismissInput: () -> Unit,
    state: EngineSessionState,
    isPrivate: Boolean,
    onSubmit: (String) -> Unit,
    onReloadOrStop: () -> Unit,
    onEditingChange: (Boolean) -> Unit,
    onQueryChange: (String) -> Unit,
    fill: AddressFill,
    onOpenSecurity: () -> Unit,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue(UrlDisplay.host(state.url))) }
    val setFocused: (Boolean) -> Unit = {
        if (it != focused) {
            focused = it
            onEditingChange(it)
        }
    }

    LaunchedEffect(focused) {
        field = fieldFor(state.url, focused)
        // Ao focar a URL atual vem selecionada: ainda não é uma consulta, sem sugestões.
        onQueryChange("")
    }
    LaunchedEffect(fill.pending) {
        field = fill.take()?.also { onQueryChange(it.text) } ?: return@LaunchedEffect
    }
    // Qualquer navegação (Enter, link, voltar) encerra a edição. Não depende do callback de foco,
    // que pode não chegar quando a GeckoView puxa o foco ao começar a carregar.
    LaunchedEffect(state.url) {
        if (focused) {
            dismissInput()
            setFocused(false)
        }
        field = TextFieldValue(UrlDisplay.host(state.url))
    }

    val (borderPhase, borderAlpha) = rememberBorder(active = focused || state.isLoading)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .capsule(phase = { borderPhase.value }, alpha = { borderAlpha.value })
    ) {
        SecurityBadge(state = state, editing = focused, onClick = onOpenSecurity)
        if (isPrivate && !focused) PrivateChip()
        AddressField(
            value = field,
            onValueChange = {
                if (it.text != field.text) onQueryChange(it.text)
                field = it
            },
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
            onClear = {
                field = TextFieldValue("")
                onQueryChange("")
            },
            onReloadOrStop = onReloadOrStop
        )
    }
}

private fun Modifier.capsule(phase: () -> Float, alpha: () -> Float): Modifier = this
    .fillMaxWidth()
    .padding(horizontal = 12.dp, vertical = 8.dp)
    .height(52.dp)
    .glass(CapsuleShape)
    .neonBorder(CapsuleShape, phase = phase, alpha = alpha)
    .padding(start = 4.dp, end = 4.dp)

/** Borda girando enquanto edita ou carrega; apagada em repouso. Lidos só na fase de desenho. */
@Composable
private fun rememberBorder(active: Boolean): Pair<State<Float>, State<Float>> {
    val phase = rememberBorderPhase(BORDER_PERIOD_MS, "address-border", enabled = active)
    val alpha = animateFloatAsState(if (active) 1f else IDLE_BORDER_ALPHA, tweenMotion(Motion.MEDIUM), label = "border")
    return phase to alpha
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
                "Pesquise no Google ou digite um endereço",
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
            cursorBrush = SolidColor(NeonPalette.Red),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { onSubmit() }),
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = "Barra de endereço" }
                .onFocusChanged { onFocusChange(it.isFocused) }
        )
    }
}

/** Cadeado do site: tocar abre o painel de segurança. Digitando ou na página inicial é só a lupa. */
@Composable
private fun SecurityBadge(state: EngineSessionState, editing: Boolean, onClick: () -> Unit) {
    val search = editing || UrlDisplay.isHome(state.url)
    val (icon, tint, label) = when {
        search -> Triple(NeonIcons.Search, NeonPalette.Red, "Pesquisa")
        UrlDisplay.isPanel(state.url) -> Triple(NeonIcons.Shield, NeonPalette.Signal, "Página do navegador")
        state.isSecure -> Triple(NeonIcons.Lock, NeonPalette.Signal, "Conexão segura")
        else -> Triple(NeonIcons.Globe, NeonPalette.Warning, "Conexão não segura")
    }
    val tap = if (search || UrlDisplay.isPanel(state.url)) {
        Modifier
    } else {
        Modifier.clickable(onClickLabel = "Abrir painel de segurança", role = Role.Button, onClick = onClick)
    }
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(42.dp).clip(CapsuleShape).then(tap)) {
        Crossfade(targetState = icon to tint, animationSpec = tweenMotion(Motion.FAST), label = "security") { (i, t) ->
            Icon(i, label, tint = t, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun PrivateChip() {
    Text(
        "PRIV",
        style = MonoLabel,
        color = NeonPalette.White,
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
    val pop = springMotion<Float>(playful = true)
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
