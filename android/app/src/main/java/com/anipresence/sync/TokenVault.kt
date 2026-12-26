package com.anipresence.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypted token storage backed by the Android Keystore (AES-GCM).
 * Tokens are never written to plain preferences or logs.
 */
class TokenVault(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("anipresence_secure_tokens", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun put(key: String, value: String?) {
        if (value.isNullOrBlank()) {
            remove(key)
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ct = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(key, Base64.encodeToString(ct, Base64.NO_WRAP))
            .putString("$key.iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
    }

    fun get(key: String): String? = try {
        val ctB64 = prefs.getString(key, null) ?: return null
        val ivB64 = prefs.getString("$key.iv", null) ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE, key(),
            GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP))
        )
        String(
            cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)),
            Charsets.UTF_8
        )
    } catch (t: Throwable) {
        null
    }

    fun remove(key: String) {
        prefs.edit().remove(key).remove("$key.iv").apply()
    }

    fun has(key: String): Boolean = get(key) != null

    companion object {
        private const val KEY_ALIAS = "anipresence_token_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        const val ANILIST_TOKEN = "anilist_access_token"
        const val ANILIST_REFRESH_TOKEN = "anilist_refresh_token"
        const val MAL_ACCESS_TOKEN = "mal_access_token"
        const val MAL_REFRESH_TOKEN = "mal_refresh_token"
        const val MAL_EXPIRY_EPOCH_SEC = "mal_expiry_epoch_sec"
    }
}
