package io.github.gzimbra.searchmaster.engine.gecko

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

/**
 * Proteções do motor, no espírito do Brave e do Firefox rigoroso: rastreadores bloqueados e cookies
 * isolados por site já na primeira abertura. O usuário muda no painel; vale para as próximas páginas.
 */
internal class GeckoProtections(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("protections", Context.MODE_PRIVATE)

    fun apply(runtime: GeckoRuntime) {
        val settings = runtime.settings
        applyTracking(settings.contentBlocking)
        settings.setAllowInsecureConnections(
            if (flag(HTTPS)) GeckoRuntimeSettings.HTTPS_ONLY else GeckoRuntimeSettings.ALLOW_ALL
        )
        settings.setGlobalPrivacyControl(flag(GPC))
        settings.setFingerprintingProtection(flag(FINGERPRINT))
        settings.setFingerprintingProtectionPrivateBrowsing(true)
        val resolver = DNS_SERVERS[choice(DNS)]
        if (resolver == null) {
            settings.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_OFF)
        } else {
            settings.setTrustedRecursiveResolverUri(resolver)
            settings.setTrustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_FIRST)
        }
    }

    private fun applyTracking(blocking: ContentBlocking.Settings) {
        val (level, categories) = when (choice(TRACKING)) {
            "off" -> ContentBlocking.EtpLevel.NONE to ContentBlocking.AntiTracking.NONE
            "standard" -> ContentBlocking.EtpLevel.DEFAULT to ContentBlocking.AntiTracking.DEFAULT
            else -> ContentBlocking.EtpLevel.STRICT to ContentBlocking.AntiTracking.STRICT
        }
        val on = level != ContentBlocking.EtpLevel.NONE
        blocking.setEnhancedTrackingProtectionLevel(level)
        blocking.setAntiTracking(categories)
        blocking.setStrictSocialTrackingProtection(level == ContentBlocking.EtpLevel.STRICT)
        // Cada site tem o próprio pote de cookies: o rastreador não reconhece você no site seguinte.
        blocking.setCookieBehavior(
            if (on) {
                ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS
            } else {
                ContentBlocking.CookieBehavior.ACCEPT_ALL
            }
        )
        blocking.setCookiePurging(on)
        // Exceções mantidas pela Mozilla: sem elas o modo rigoroso quebra login e pagamento em sites comuns.
        blocking.setAllowListBaselineTrackingProtection(true)
        blocking.setAllowListConvenienceTrackingProtection(true)
        blocking.setQueryParameterStrippingEnabled(flag(LINKS))
        blocking.setQueryParameterStrippingPrivateBrowsingEnabled(true)
        blocking.setSafeBrowsing(
            if (flag(PHISHING)) ContentBlocking.SafeBrowsing.DEFAULT else ContentBlocking.SafeBrowsing.NONE
        )
    }

    /** false = opção ou valor desconhecido. */
    fun set(id: String, value: Any): Boolean {
        val item = ITEMS.firstOrNull { it.id == id } ?: return false
        val isSwitch = item.options.isEmpty() && value is Boolean
        val isChoice = item.options.any { it.value == value }
        if (isSwitch) prefs.edit { putBoolean(id, value as Boolean) }
        if (isChoice) prefs.edit { putString(id, value.toString()) }
        return isSwitch || isChoice
    }

    fun toJson(): JSONArray = JSONArray().apply {
        ITEMS.forEach { item ->
            val json = JSONObject().put("id", item.id).put("label", item.label).put("text", item.text)
            if (item.options.isEmpty()) {
                json.put("value", flag(item.id))
            } else {
                json.put("value", choice(item.id)).put("options", item.optionsJson())
            }
            put(json)
        }
    }

    private fun flag(id: String) = prefs.getBoolean(id, id in ON_BY_DEFAULT)

    private fun choice(id: String): String {
        val options = ITEMS.first { it.id == id }.options
        return prefs.getString(id, null)?.takeIf { v -> options.any { it.value == v } } ?: options.first().value
    }

    private class Option(val value: String, val label: String, val text: String)

    /** Sem [options] é liga/desliga; com elas, a primeira é o padrão. */
    private class Item(val id: String, val label: String, val text: String, val options: List<Option> = emptyList()) {
        fun optionsJson() = JSONArray().also { array ->
            options.forEach {
                array.put(JSONObject().put("value", it.value).put("label", it.label).put("text", it.text))
            }
        }
    }

    private companion object {
        const val TRACKING = "tracking"
        const val HTTPS = "https"
        const val DNS = "dns"
        const val GPC = "gpc"
        const val FINGERPRINT = "fingerprint"
        const val LINKS = "links"
        const val PHISHING = "phishing"
        val ON_BY_DEFAULT = setOf(GPC, FINGERPRINT, LINKS, PHISHING)

        val DNS_SERVERS = mapOf(
            "cloudflare" to "https://mozilla.cloudflare-dns.com/dns-query",
            "quad9" to "https://dns.quad9.net/dns-query",
            "adguard" to "https://dns.adguard-dns.com/dns-query"
        )

        val ITEMS = listOf(
            Item(
                TRACKING,
                "Bloqueio de rastreadores",
                "Impede que empresas de rastreamento carreguem e separa os cookies de cada site.",
                listOf(
                    Option("strict", "Rigoroso", "Bloqueia as listas da Mozilla. Alguns sites podem falhar."),
                    Option("standard", "Padrão", "Bloqueia o principal e deixa passar o que costuma quebrar páginas."),
                    Option("off", "Desligado", "Nada é bloqueado e os cookies são compartilhados entre sites.")
                )
            ),
            Item(
                FINGERPRINT,
                "Disfarçar o aparelho",
                "Dá respostas menos exatas a quem tenta reconhecer seu aparelho pelas características dele."
            ),
            Item(LINKS, "Limpar links", "Retira códigos de rastreamento, como fbclid, dos endereços que você abre."),
            Item(GPC, "Pedir para não vender meus dados", "Envia o sinal Global Privacy Control a todos os sites."),
            Item(
                PHISHING,
                "Alertar sobre sites perigosos",
                "Avisa antes de abrir páginas de golpe ou com vírus, pela lista do Google Safe Browsing."
            ),
            Item(
                HTTPS,
                "Só HTTPS",
                "Recusa páginas sem criptografia. Sites antigos que só têm HTTP deixam de abrir."
            ),
            Item(
                DNS,
                "DNS criptografado",
                "Esconde do provedor de internet os nomes dos sites que você procura.",
                listOf(
                    Option("off", "O da sua rede", "Seu provedor vê os nomes dos sites."),
                    Option("cloudflare", "Cloudflare", "Rápido. A Cloudflare vê os nomes no lugar do provedor."),
                    Option("quad9", "Quad9", "Fundação suíça sem fins lucrativos. Recusa endereços maliciosos."),
                    Option("adguard", "AdGuard", "Recusa também servidores de anúncio e rastreamento.")
                )
            )
        )
    }
}
