package io.github.gzimbra.searchmaster

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Patterns
import io.github.gzimbra.searchmaster.feature.browser.AddressInput
import java.io.File

/**
 * Converte o que outro app mandou (link, PDF/HTML local, texto compartilhado, busca) em URL para
 * abrir numa aba. null = nada a abrir.
 */
internal object IncomingIntents {
    private val schemes = setOf("http", "https", "content", "file")

    fun urlFor(context: Context, intent: Intent?): String? {
        intent ?: return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data?.let { viewable(context, it, intent.flags) }

            Intent.ACTION_SEND -> intent.getStringExtra(Intent.EXTRA_TEXT)?.let(::fromSharedText)

            Intent.ACTION_WEB_SEARCH, Intent.ACTION_SEARCH ->
                intent.getStringExtra(SearchManager.QUERY)?.takeIf { it.isNotBlank() }?.let { AddressInput.toUrl(it) }

            else -> null
        }
    }

    private fun viewable(context: Context, uri: Uri, flags: Int): String? {
        val scheme = uri.scheme?.lowercase()
        val allowed = scheme in schemes && !(scheme == "file" && pointsIntoAppData(context, uri))
        if (allowed && scheme == "content") keepReadAccess(context, uri, flags)
        return if (allowed) uri.toString() else null
    }

    /** Outro app não pode mandar abrir arquivo privado do navegador (cookies, banco, senhas). */
    private fun pointsIntoAppData(context: Context, uri: Uri): Boolean {
        val target = uri.path?.let { runCatching { File(it).canonicalPath }.getOrNull() } ?: return true
        val dataDir = File(context.applicationInfo.dataDir).canonicalPath
        return target == dataDir || target.startsWith("$dataDir/")
    }

    /**
     * Arquivos do seletor do sistema dão permissão persistente: a aba continua lendo depois de
     * reabrir o app. Outras URIs (WhatsApp, Drive) só valem enquanto o app está aberto.
     */
    private fun keepReadAccess(context: Context, uri: Uri, flags: Int) {
        if (flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION == 0) return
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    /** Texto compartilhado: primeira URL que aparecer, senão busca pelo texto inteiro. */
    private fun fromSharedText(text: String): String? {
        val trimmed = text.trim().ifEmpty { return null }
        val match = Patterns.WEB_URL.matcher(trimmed)
        return if (match.find()) AddressInput.toUrl(match.group()) else AddressInput.toUrl(trimmed)
    }
}
