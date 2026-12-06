package io.miro.shah.core.coach.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Production [SecretStore]: an AES-256 key generated inside AndroidKeyStore (non-exportable, GCM only, random IV
 * enforced) encrypts the AI keys; the ciphertext lives in a private SharedPreferences file that is excluded from
 * backups by `:app` (see NOTES-coach.md). Not unit-tested on the JVM (no AndroidKeyStore there); the crypto
 * envelope is shared with [AesGcmSecretStore], which is.
 */
object AndroidKeystoreSecrets {
    const val KEY_ALIAS = "shah_ai_keys_v1"
    const val PREFS = "shah_ai_keys"

    fun create(context: Context): SecretStore =
        AesGcmSecretStore(key = ::keystoreKey, store = PrefsStore(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)),
            keyGeneratesIv = true)

    @Synchronized
    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return gen.generateKey()
    }

    private class PrefsStore(private val prefs: SharedPreferences) : KeyValueStore {
        override fun getString(name: String): String? = prefs.getString(name, null)
        override fun putString(name: String, value: String) { prefs.edit().putString(name, value).apply() }
        override fun remove(name: String) { prefs.edit().remove(name).apply() }
    }
}
