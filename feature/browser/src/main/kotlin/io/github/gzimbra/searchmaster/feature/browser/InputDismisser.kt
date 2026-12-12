package io.github.gzimbra.searchmaster.feature.browser

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView

/**
 * Fecha o teclado e tira o foco da barra de endereço. Três camadas porque nenhuma sozinha basta
 * com a GeckoView na mesma janela: o controller do Compose ignora o hide quando o foco já mudou de
 * View, e clearFocus não derruba o IME quando a GeckoView vira alvo de entrada.
 */
@Composable
internal fun rememberInputDismisser(): () -> Unit {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    return remember(focus, keyboard, view) {
        {
            focus.clearFocus(force = true)
            keyboard?.hide()
            val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(view.windowToken, 0)
        }
    }
}
