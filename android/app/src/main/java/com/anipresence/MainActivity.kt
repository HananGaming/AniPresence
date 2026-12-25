package com.anipresence

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.anipresence.core.Analyzer
import com.anipresence.data.SettingsStore
import com.anipresence.detection.PlaybackRepository
import com.anipresence.presence.DiscordNative
import com.anipresence.sync.AniListClient
import com.anipresence.sync.MalClient
import com.anipresence.sync.MalPkce
import com.anipresence.sync.TokenVault
import java.util.concurrent.Executors

/**
 * Single-activity UI (framework views — no Compose dependency in this
 * build). Handles onboarding (notification access), provider linking
 * (AniList implicit / MAL PKCE deep-link returns), and feature toggles.
 */
class MainActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var settings: SettingsStore
    private lateinit var vault: TokenVault

    private lateinit var tvDetection: TextView
    private lateinit var tvPresence: TextView
    private lateinit var tvAccounts: TextView
    private lateinit var tvNowPlaying: TextView

    private val playbackListener: (com.anipresence.core.PlaybackEvent?) -> Unit = {
        runOnUiThread { refresh() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        vault = TokenVault(this)
        initDiscordSdkIfBundled()
        setContentView(buildUi())
        requestNotificationPermissionIfNeeded()
        handleDeepLink(intent)
    }

    override fun onResume() {
        super.onResume()
        PlaybackRepository.addListener(playbackListener)
        refresh()
    }

    override fun onPause() {
        PlaybackRepository.removeListener(playbackListener)
        super.onPause()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLink(intent)
    }

    // ---- UI ---------------------------------------------------------------

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 64, 48, 48)
        }
        fun title(text: String) = TextView(this).apply {
            this.text = text
            textSize = 26f
            setPadding(0, 0, 0, 16)
        }
        fun label(): TextView = TextView(this).apply {
            textSize = 15f
            setPadding(0, 8, 0, 8)
        }
        fun button(text: String, onClick: () -> Unit) = Button(this).apply {
            this.text = text
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 12, 0, 12) }
        }
        fun check(text: String, get: () -> Boolean, set: (Boolean) -> Unit) =
            CheckBox(this).apply {
                this.text = text
                isChecked = get()
                setOnCheckedChangeListener { _, v -> set(v) }
            }

        tvDetection = label()
        tvPresence = label()
        tvAccounts = label()
        tvNowPlaying = label().apply { textSize = 16f }

        root.addView(title("AniPresence"))
        root.addView(
            TextView(this).apply {
                text = "Detects what's playing on this device, syncs anime " +
                    "progress to AniList / MyAnimeList, and publishes Discord " +
                    "presence (Watching anime, Listening to music)."
                textSize = 14f
            }
        )
        root.addView(button("Grant notification access (required)") {
            startActivity(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            )
        })
        root.addView(tvDetection)
        root.addView(TextView(this).apply { text = "Now playing"; textSize = 18f })
        root.addView(tvNowPlaying)

        root.addView(TextView(this).apply {
            text = "Discord presence"; textSize = 18f
            setPadding(0, 32, 0, 8)
        })
        root.addView(tvPresence)
        root.addView(check("Publish Discord presence", { settings.presenceEnabled }) {
            settings.presenceEnabled = it
            refresh()
        })
        root.addView(check("Music presence (Listening)", { settings.musicPresenceEnabled }) {
            settings.musicPresenceEnabled = it
        })
        root.addView(check("Generic video presence (Watching)", { settings.genericVideoPresenceEnabled }) {
            settings.genericVideoPresenceEnabled = it
        })

        root.addView(TextView(this).apply {
            text = "List sync"; textSize = 18f
            setPadding(0, 32, 0, 8)
        })
        root.addView(tvAccounts)
        root.addView(check("Sync anime progress", { settings.syncEnabled }) {
            settings.syncEnabled = it
        })
        root.addView(button("Connect AniList") { connectAniList() })
        root.addView(button("Connect MyAnimeList") { connectMal() })
        root.addView(
            TextView(this).apply {
                text = "Setup: put client IDs in android/gradle.properties " +
                    "(anilistClientId, malClientId, discordAppId) and register " +
                    "redirect URIs anipresence://anilist-auth and " +
                    "anipresence://mal-auth in each provider's app settings."
                textSize = 13f
            }
        )

        val scroll = ScrollView(this)
        scroll.addView(root)
        return scroll
    }

    private fun refresh() {
        if (!::tvDetection.isInitialized) return
        val granted = isNotificationAccessGranted()
        tvDetection.text = if (granted) {
            "Notification access: granted ✓"
        } else {
            "Notification access: not granted — media detection is off."
        }

        val ev = PlaybackRepository.current
        tvNowPlaying.text = if (ev == null) {
            "Nothing detected. Play music/a video, then check you granted access."
        } else {
            val a = Analyzer.analyze(ev)
            buildString {
                appendLine("${ev.title.ifBlank { ev.displayTitle }}  (${ev.packageName})")
                appendLine("Kind: ${a.kind.wire} · State: ${ev.state} · Series: ${a.series}")
                if (a.episode != null) appendLine("Episode: ${a.episode}")
                if (ev.artist.isNotBlank()) appendLine("Artist: ${ev.artist}")
            }
        }

        val discordInstalled = try {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo("com.discord", 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        tvPresence.text = buildString {
            appendLine("Discord app installed: ${if (discordInstalled) "yes" else "no (needed for presence)"}")
            appendLine("SDK bundled: ${if (BuildConfig.HAS_DISCORD_SDK) "yes" else "no — add discord_partner_sdk.aar"}")
            appendLine("App ID configured: ${if (BuildConfig.DISCORD_APP_ID != 0L) "yes" else "no"}")
            appendLine("Native bridge loads: ${if (DiscordNative.libraryLoaded) "yes" else "no"}")
        }

        tvAccounts.text = buildString {
            appendLine("AniList: ${accountState("anilist", TokenVault.ANILIST_TOKEN, BuildConfig.ANILIST_CLIENT_ID)}")
            appendLine("MAL: ${accountState("mal", TokenVault.MAL_ACCESS_TOKEN, BuildConfig.MAL_CLIENT_ID)}")
        }
    }

    private fun accountState(provider: String, tokenKey: String, clientId: String): String {
        if (clientId.isBlank()) return "client ID not set"
        if (vault.get(tokenKey) != null) return "connected ✓"
        if (settings.needsReauth(provider)) return "expired — tap Connect to re-link"
        return "not connected"
    }

    private fun isNotificationAccessGranted(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver, "enabled_notification_listeners"
        ).orEmpty()
        return enabled.split(":").any {
            it.contains(packageName) && it.contains("MediaNotificationListenerService")
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    // ---- Provider linking ---------------------------------------------------

    private fun openBrowser(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { toast("No browser available") }
    }

    private fun connectAniList() {
        val id = BuildConfig.ANILIST_CLIENT_ID
        if (id.isBlank()) {
            toast("Set anilistClientId in android/gradle.properties first")
            return
        }
        openBrowser(AniListClient.authorizeUrl(id))
    }

    private fun connectMal() {
        val id = BuildConfig.MAL_CLIENT_ID
        if (id.isBlank()) {
            toast("Set malClientId in android/gradle.properties first")
            return
        }
        val verifier = MalPkce.newVerifier()
        val state = MalPkce.newState()
        settings.saveMalPkce(verifier, state)
        openBrowser(MalClient(id).authorizeUrl(verifier, state))
    }

    private fun handleDeepLink(intent: Intent?) {
        val data: Uri = intent?.data ?: return
        when (data.host) {
            "anilist-auth" -> {
                val token = data.fragment
                    ?.split("&")
                    ?.firstOrNull { it.startsWith("access_token=") }
                    ?.removePrefix("access_token=")
                if (token.isNullOrBlank()) {
                    toast("AniList login failed (no token returned)")
                    return
                }
                executor.execute {
                    try {
                        val viewer = AniListClient().viewer(token)
                        vault.put(TokenVault.ANILIST_TOKEN, token)
                        settings.setNeedsReauth("anilist", false)
                        runOnUiThread {
                            toast("AniList connected as ${viewer.second}")
                            refresh()
                        }
                    } catch (t: Throwable) {
                        runOnUiThread { toast("AniList login failed: ${t.message}") }
                    }
                }
            }
            "mal-auth" -> {
                val code = data.getQueryParameter("code")
                val state = data.getQueryParameter("state")
                val expectedState = settings.malPkceState()
                val verifier = settings.malPkceVerifier()
                if (code.isNullOrBlank() || verifier.isNullOrBlank() || state != expectedState) {
                    toast("MAL login failed (bad or missing state/code)")
                    return
                }
                settings.clearMalPkce()
                executor.execute {
                    try {
                        val tokens = MalClient(BuildConfig.MAL_CLIENT_ID)
                            .exchangeCode(code, verifier)
                        vault.put(TokenVault.MAL_ACCESS_TOKEN, tokens.accessToken)
                        vault.put(TokenVault.MAL_REFRESH_TOKEN, tokens.refreshToken)
                        vault.put(
                            TokenVault.MAL_EXPIRY_EPOCH_SEC,
                            (System.currentTimeMillis() / 1000 + tokens.expiresInSeconds).toString()
                        )
                        settings.setNeedsReauth("mal", false)
                        runOnUiThread {
                            toast("MyAnimeList connected")
                            refresh()
                        }
                    } catch (t: Throwable) {
                        runOnUiThread { toast("MAL login failed: ${t.message}") }
                    }
                }
            }
        }
    }

    /**
     * The Discord Social SDK AAR (when bundled) needs its init hook called
     * with the host Activity. Referenced reflectively so the app compiles
     * and runs in builds without the AAR (stub bridge).
     */
    private fun initDiscordSdkIfBundled() {
        if (!BuildConfig.HAS_DISCORD_SDK) return
        runCatching {
            val cls = Class.forName("com.discord.socialsdk.DiscordSocialSdkInit")
            cls.getMethod("setEngineActivity", Activity::class.java)
                .invoke(null, this)
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }
}
