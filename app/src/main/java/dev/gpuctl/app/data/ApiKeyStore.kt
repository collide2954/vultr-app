package dev.gpuctl.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores the Vultr API key. Implementations must never log the key. */
interface ApiKeyStore {
    fun hasKey(): Boolean
    fun read(): String?
    fun save(key: String)
    fun clear()
}

/**
 * Encrypts the API key with an AES-256-GCM key held in the Android Keystore. The Keystore key
 * never leaves secure hardware (where available) and cannot be exported. Only the IV and
 * ciphertext are written to SharedPreferences, which are also excluded from backup.
 *
 * If the Keystore key is lost or invalidated (e.g. after a device restore), decryption fails,
 * the stored ciphertext is discarded and the user is asked to enter the key again.
 */
class KeystoreApiKeyStore(context: Context) : ApiKeyStore {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun hasKey(): Boolean = prefs.contains(PREF_CIPHERTEXT)

    override fun read(): String? {
        val iv = prefs.getString(PREF_IV, null) ?: return null
        val ct = prefs.getString(PREF_CIPHERTEXT, null) ?: return null
        return try {
            val secretKey = existingKey() ?: run { clear(); return null }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, Base64.decode(iv, Base64.NO_WRAP)))
            cipher.updateAAD(AAD)
            String(cipher.doFinal(Base64.decode(ct, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            // Do not include exception details: they are not secret, but keep logs empty anyway.
            clear()
            null
        } catch (e: IllegalArgumentException) {
            clear()
            null
        }
    }

    override fun save(key: String) {
        val trimmed = key.trim()
        require(trimmed.isNotEmpty()) { "API key is empty" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: createKey()) // Keystore picks a random IV
        cipher.updateAAD(AAD)
        val ct = cipher.doFinal(trimmed.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(PREF_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .putString(PREF_CIPHERTEXT, Base64.encodeToString(ct, Base64.NO_WRAP))
            .apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
        try {
            keyStore().deleteEntry(KEY_ALIAS)
        } catch (e: GeneralSecurityException) {
            // Nothing stored under the alias; the ciphertext is gone either way.
        }
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? =
        (keyStore().getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey

    private fun createKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "vultr_api_key_aes"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val PREFS = "secure_store"
        const val PREF_IV = "api_key_iv"
        const val PREF_CIPHERTEXT = "api_key_ct"
        val AAD = "vultr-api-key-v1".toByteArray(Charsets.UTF_8)
    }
}
