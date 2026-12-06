package io.miro.shah.core.coach.security

import io.miro.shah.core.coach.config.Provider
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Where AI keys live: one per provider ("changing provider keeps each provider's key separately", S2).
 * Implementations never log the key. The UI shows only [last4].
 */
interface SecretStore {
    fun get(provider: Provider): String?
    fun put(provider: Provider, secret: String)
    fun remove(provider: Provider)
    fun last4(provider: Provider): String? = get(provider)?.takeLast(4)
}

/** Plain string storage for ciphertext (SharedPreferences on Android, a map in tests). */
interface KeyValueStore {
    fun getString(name: String): String?
    fun putString(name: String, value: String)
    fun remove(name: String)
}

/**
 * AES-256/GCM envelope: a fresh 12-byte IV per write, the provider name as associated data (a ciphertext copied
 * to another provider's slot fails to decrypt), stored as base64(iv || ciphertext+tag). On Android the
 * [SecretKey] comes from AndroidKeyStore and never leaves it ([AndroidKeystoreSecrets]); on the JVM tests use a
 * software key. A value that fails to decrypt (key invalidated, tampering) is treated as absent and removed.
 */
class AesGcmSecretStore(
    private val key: () -> SecretKey,
    private val store: KeyValueStore,
    private val random: SecureRandom = SecureRandom(),
    /** AndroidKeyStore keys generate their own IV ([Cipher.getIV]) and refuse caller-provided ones. */
    private val keyGeneratesIv: Boolean = false,
) : SecretStore {
    override fun get(provider: Provider): String? {
        val stored = store.getString(slot(provider)) ?: return null
        return try {
            val bytes = Base64.getDecoder().decode(stored)
            require(bytes.size > IV_BYTES + TAG_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BYTES * 8, bytes, 0, IV_BYTES))
            cipher.updateAAD(provider.name.toByteArray())
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        } catch (e: javax.crypto.AEADBadTagException) {
            store.remove(slot(provider)) // tampered, or encrypted with a key that no longer exists
            null
        } catch (e: IllegalArgumentException) {
            store.remove(slot(provider)) // not our format
            null
        } catch (e: Exception) {
            null // e.g. keystore temporarily unavailable: keep the ciphertext and try again later
        }
    }

    override fun put(provider: Provider, secret: String) {
        val trimmed = secret.trim()
        require(trimmed.isNotEmpty()) { "empty key" }
        require(provider != Provider.NONE)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        if (keyGeneratesIv) cipher.init(Cipher.ENCRYPT_MODE, key())
        else cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(TAG_BYTES * 8, ByteArray(IV_BYTES).also(random::nextBytes)))
        cipher.updateAAD(provider.name.toByteArray())
        val ct = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        check(iv.size == IV_BYTES) { "unexpected IV size" }
        store.putString(slot(provider), Base64.getEncoder().encodeToString(iv + ct))
    }

    override fun remove(provider: Provider) = store.remove(slot(provider))

    private fun slot(p: Provider) = "ai_key_${p.name.lowercase()}"

    companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BYTES = 16
    }
}

/** In-memory store for JVM tests and previews. Never use in production builds. */
class InMemorySecretStore : SecretStore {
    private val map = HashMap<Provider, String>()
    override fun get(provider: Provider) = synchronized(map) { map[provider] }
    override fun put(provider: Provider, secret: String) = synchronized(map) { map[provider] = secret.trim() }
    override fun remove(provider: Provider) { synchronized(map) { map.remove(provider) } }
}
