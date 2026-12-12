package io.github.gzimbra.searchmaster.feature.settings

import android.accounts.AccountManager
import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.gzimbra.searchmaster.data.GoogleAccountStore
import io.github.gzimbra.searchmaster.designsystem.NeonIcons

private const val GOOGLE_ACCOUNT_TYPE = "com.google"

/**
 * Escolha da conta pelo seletor do próprio Android (AccountManager.newChooseAccountIntent):
 * mostra as contas Google do aparelho sem permissão GET_ACCOUNTS e sem projeto no Google Cloud.
 * O app recebe só o e-mail. O login de verdade nos serviços do Google acontece na web, dentro do
 * GeckoView, e fica salvo nos cookies do perfil (abas normais; abas privadas não guardam).
 */
@Composable
internal fun GoogleAccountSection(store: GoogleAccountStore, onOpenUrl: (String) -> Unit) {
    val account by store.account.collectAsStateWithLifecycle()
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)?.let(store::set)
        }
    }
    val pick = {
        chooser.launch(
            AccountManager.newChooseAccountIntent(null, null, arrayOf(GOOGLE_ACCOUNT_TYPE), null, null, null, null)
        )
    }

    Section("CONTA GOOGLE") {
        val email = account
        if (email == null) {
            ActionItem(
                NeonIcons.Account,
                "Escolher conta do aparelho",
                "Usa as contas Google já logadas no Android",
                onClick = pick
            )
        } else {
            ActionItem(NeonIcons.Account, email, "Toque para trocar de conta", onClick = pick)
            ActionItem(
                NeonIcons.Globe,
                "Entrar no Google no navegador",
                "Gmail, YouTube e Drive ficam logados nas abas normais",
                onClick = { onOpenUrl(googleSignInUrl(email)) }
            )
            ActionItem(NeonIcons.Close, "Desvincular conta", "Não apaga dados importados", onClick = {
                store.set(null)
            })
        }
    }
}

internal fun googleSignInUrl(email: String): String = Uri.parse("https://accounts.google.com/AccountChooser")
    .buildUpon()
    .appendQueryParameter("Email", email)
    .appendQueryParameter("continue", "https://myaccount.google.com/")
    .build()
    .toString()
