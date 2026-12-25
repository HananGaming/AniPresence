package com.anipresence.data

import android.content.Context
import android.content.SharedPreferences

/** Plain (non-secret) settings. Tokens live in [TokenVault], never here. */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("anipresence_settings", Context.MODE_PRIVATE)

    var presenceEnabled: Boolean
        get() = prefs.getBoolean("presence_enabled", true)
        set(v) = prefs.edit().putBoolean("presence_enabled", v).apply()

    var musicPresenceEnabled: Boolean
        get() = prefs.getBoolean("music_presence_enabled", true)
        set(v) = prefs.edit().putBoolean("music_presence_enabled", v).apply()

    var genericVideoPresenceEnabled: Boolean
        get() = prefs.getBoolean("generic_video_presence_enabled", true)
        set(v) = prefs.edit().putBoolean("generic_video_presence_enabled", v).apply()

    var syncEnabled: Boolean
        get() = prefs.getBoolean("sync_enabled", true)
        set(v) = prefs.edit().putBoolean("sync_enabled", v).apply()

    /** Per-provider "token rejected, please reconnect" flags for the UI. */
    fun needsReauth(provider: String): Boolean = prefs.getBoolean("reauth_$provider", false)
    fun setNeedsReauth(provider: String, v: Boolean) {
        prefs.edit().putBoolean("reauth_$provider", v).apply()
    }

    /** Per-package mode override: "anime" | "music" | "ignore" (null = auto). */
    fun packageMode(packageName: String): String? =
        prefs.getString("pkg_mode_$packageName", null)

    fun setPackageMode(packageName: String, mode: String?) {
        val e = prefs.edit()
        if (mode == null) e.remove("pkg_mode_$packageName") else e.putString("pkg_mode_$packageName", mode)
        e.apply()
    }

    // MAL PKCE session (verifier is not a credential by itself, but keep it
    // out of logs; it is cleared as soon as the exchange completes).
    fun saveMalPkce(verifier: String, state: String) {
        prefs.edit()
            .putString("mal_pkce_verifier", verifier)
            .putString("mal_pkce_state", state)
            .apply()
    }

    fun malPkceVerifier(): String? = prefs.getString("mal_pkce_verifier", null)
    fun malPkceState(): String? = prefs.getString("mal_pkce_state", null)
    fun clearMalPkce() {
        prefs.edit().remove("mal_pkce_verifier").remove("mal_pkce_state").apply()
    }

    fun putString(key: String, value: String?) {
        val e = prefs.edit()
        if (value == null) e.remove(key) else e.putString(key, value)
        e.apply()
    }

    fun getString(key: String): String? = prefs.getString(key, null)
}
