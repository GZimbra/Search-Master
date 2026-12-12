package io.github.gzimbra.searchmaster.feature.browser

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

/**
 * Fecha o teclado e tira o foco da barra de endereço.
 *
 * clearFocus() não basta: fora do modo toque (teclado físico, D-pad, adb) o Compose devolve o foco
 * ao primeiro focável da árvore, que é a própria barra, e o IME volta. O foco vai para um nó
 * invisível ([InputFocusSink]) que não edita texto.
 */
@Composable
internal fun rememberInputDismisser(sink: FocusRequester): () -> Unit {
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    return remember(sink, keyboard, view) {
        {
            runCatching { sink.requestFocus() }
            keyboard?.hide()
            val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(view.windowToken, 0)
        }
    }
}

/** Nó focável de tamanho zero que recebe o foco ao sair da edição. */
@Composable
internal fun InputFocusSink(sink: FocusRequester) {
    Box(Modifier.size(0.dp).focusRequester(sink).focusable())
}
