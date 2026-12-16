package io.github.gzimbra.searchmaster.engine

/** Login salvo, já decifrado, entregue ao motor só no momento do preenchimento. */
class StoredLogin(val id: String, val origin: String, val username: String, val password: String) {
    override fun toString(): String = "StoredLogin(origin=$origin, username=$username)"
}

/**
 * Fonte de senhas para o preenchimento automático do motor. Implementada em core:data
 * (Room + Android Keystore); o motor nunca vê o banco nem a chave.
 */
interface LoginStorage {
    /** Logins cujo host é [domain] ou um subdomínio/domínio-pai dele. Chamado fora da main thread. */
    suspend fun loginsFor(domain: String): List<StoredLogin>
}
