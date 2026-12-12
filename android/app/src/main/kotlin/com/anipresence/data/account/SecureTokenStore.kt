package com.anipresence.data.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.gson.Gson
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores provider tokens encrypted with an Android Keystore AES-GCM key.
 *
 * Ciphertext (IV + payload) is kept in private SharedPreferences as Base64.
 * The key never leaves the Keystore, and no token is ever written in plain
 * text or logged. Failures are reported as `null`/`false` instead of throwing.
 */
class SecureTokenStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        PREFERENCES_NAME,
        Context.MODE_PRIVATE,
    )
    private val gson = Gson()

    @Synchronized
    fun save(provider: Provider, tokens: AuthTokens, userName: String? = null): Boolean = try {
        val payload = gson.toJson(tokens)
        val encrypted = encrypt(payload) ?: return false
        preferences.edit()
            .putString(provider.id, encrypted)
            .apply {
                if (userName != null) putString(userLabelKey(provider), userName)
            }
            .commit()
    } catch (_: Exception) {
        false
    }

    @Synchronized
    fun load(provider: Provider): AuthTokens? = try {
        val encrypted = preferences.getString(provider.id, null) ?: return null
        val payload = decrypt(encrypted) ?: return null
        gson.fromJson(payload, AuthTokens::class.java)
    } catch (_: Exception) {
        null
    }

    @Synchronized
    fun userName(provider: Provider): String? =
        preferences.getString(userLabelKey(provider), null)

    @Synchronized
    fun clear(provider: Provider): Boolean =
        preferences.edit()
            .remove(provider.id)
            .remove(userLabelKey(provider))
            .commit()

    private fun encrypt(plaintext: String): String? {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        return encoder.encodeToString(iv) + ":" + encoder.encodeToString(ciphertext)
    }

    private fun decrypt(encoded: String): String? {
        val separator = encoded.indexOf(':')
        if (separator <= 0) return null
        val decoder = Base64.getDecoder()
        val iv = decoder.decode(encoded.substring(0, separator))
        val ciphertext = decoder.decode(encoded.substring(separator + 1))
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun userLabelKey(provider: Provider) = "${provider.id}.user"

    private companion object {
        const val PREFERENCES_NAME = "secure_accounts"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "anipresence_tokens_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
