package io.github.gzimbra.searchmaster.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Conta Google escolhida no seletor do sistema. Guarda só o e-mail: sem token, sem senha.
 * Serve para pré-preencher o login do Google na web (login_hint) e para mostrar o perfil.
 */
class GoogleAccountStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val _account = MutableStateFlow(prefs.getString(KEY, null))
    val account: StateFlow<String?> = _account.asStateFlow()

    fun set(email: String?) {
        prefs.edit().apply { if (email == null) remove(KEY) else putString(KEY, email) }.apply()
        _account.value = email
    }

    private companion object {
        const val PREFS = "google_account"
        const val KEY = "email"
    }
}
