package io.github.gzimbra.searchmaster.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM com chave não exportável no Android Keystore. IV aleatório por senha (gerado
 * pelo Keystore; GCM com IV repetido quebra a confidencialidade). A origem entra como AAD:
 * trocar o ciphertext de linha no banco faz a decifragem falhar em vez de entregar a senha
 * de um site para outro.
 *
 * Sem setUserAuthenticationRequired: o preenchimento é automático. Quem tem o aparelho
 * desbloqueado e root consegue usar a chave; isso é o mesmo modelo do Chrome e do Firefox.
 */
class LoginCipher(private val alias: String = DEFAULT_ALIAS) {
    class Sealed(val iv: ByteArray, val ciphertext: ByteArray)

    fun encrypt(plain: String, origin: String): Sealed {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        cipher.updateAAD(origin.toByteArray())
        return Sealed(cipher.iv, cipher.doFinal(plain.toByteArray()))
    }

    fun decrypt(sealed: Sealed, origin: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, sealed.iv))
        cipher.updateAAD(origin.toByteArray())
        return String(cipher.doFinal(sealed.ciphertext))
    }

    /** Apaga a chave: todas as senhas cifradas viram lixo irrecuperável. */
    fun destroyKey() {
        keyStore().deleteEntry(alias)
    }

    @Synchronized
    private fun key(): SecretKey {
        (keyStore().getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_ALIAS = "searchmaster.logins.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val KEY_BITS = 256
    }
}
