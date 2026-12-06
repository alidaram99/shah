package io.miro.shah.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Named secrets that are not AI keys (today: the optional Lichess personal token for the player-level explorer).
 * Same envelope as `:core:coach`'s AI keys: AES-256-GCM, fresh IV per write, the slot name as associated data,
 * base64(iv‖ciphertext+tag) in a private SharedPreferences file that is excluded from backup and device transfer.
 * The value is never logged and never shown — only [last4].
 */
interface TokenStore {
    fun get(name: String): String?
    fun put(name: String, value: String)
    fun remove(name: String)
    fun last4(name: String): String? = get(name)?.takeLast(4)

    companion object {
        const val LICHESS = "lichess_token"
    }
}

/** Storage of the ciphertext (SharedPreferences on Android, a map in tests). */
interface CipherTextStore {
    fun read(slot: String): String?
    fun write(slot: String, value: String)
    fun delete(slot: String)
}

class AesGcmTokenStore(
    private val key: () -> SecretKey,
    private val store: CipherTextStore,
    /** AndroidKeyStore keys make their own IV and refuse a caller-provided one. */
    private val keyGeneratesIv: Boolean = false,
    private val random: SecureRandom = SecureRandom(),
) : TokenStore {
    override fun get(name: String): String? {
        val stored = store.read(slot(name)) ?: return null
        return try {
            val bytes = Base64.getDecoder().decode(stored)
            require(bytes.size > IV + TAG)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG * 8, bytes, 0, IV))
            c.updateAAD(name.toByteArray())
            String(c.doFinal(bytes, IV, bytes.size - IV), Charsets.UTF_8)
        } catch (e: javax.crypto.AEADBadTagException) {
            store.delete(slot(name)); null // restored on another phone / tampered: unusable
        } catch (e: IllegalArgumentException) {
            store.delete(slot(name)); null
        } catch (e: Exception) {
            null // Keystore busy: keep it and try later
        }
    }

    override fun put(name: String, value: String) {
        val v = value.trim()
        require(v.isNotEmpty()) { "empty value" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        if (keyGeneratesIv) c.init(Cipher.ENCRYPT_MODE, key())
        else c.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(TAG * 8, ByteArray(IV).also(random::nextBytes)))
        c.updateAAD(name.toByteArray())
        val ct = c.doFinal(v.toByteArray(Charsets.UTF_8))
        store.write(slot(name), Base64.getEncoder().encodeToString(c.iv + ct))
    }

    override fun remove(name: String) = store.delete(slot(name))

    private fun slot(name: String) = "token_$name"

    private companion object {
        const val IV = 12
        const val TAG = 16
    }
}

object AndroidKeystoreTokens {
    const val KEY_ALIAS = "shah_tokens_v1"
    /** Excluded in res/xml/data_extraction_rules.xml and backup_rules.xml. */
    const val PREFS = "shah_tokens"

    fun create(context: Context): TokenStore {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return AesGcmTokenStore(::keystoreKey, PrefsCipherText(prefs), keyGeneratesIv = true)
    }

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

    private class PrefsCipherText(private val prefs: SharedPreferences) : CipherTextStore {
        override fun read(slot: String): String? = prefs.getString(slot, null)
        override fun write(slot: String, value: String) { prefs.edit().putString(slot, value).apply() }
        override fun delete(slot: String) { prefs.edit().remove(slot).apply() }
    }
}
