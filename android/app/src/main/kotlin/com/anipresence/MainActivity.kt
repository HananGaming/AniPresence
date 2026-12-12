package com.anipresence

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import com.anipresence.playback.NotificationAccess
import com.anipresence.playback.PlaybackNotificationListener
import com.anipresence.ui.AniPresenceApp
import com.anipresence.ui.theme.AniPresenceTheme

/**
 * Single-activity entry point.
 *
 * Also receives OAuth redirects (`anipresence://oauth/<provider>`) and passes
 * them to the Compose tree exactly once. The URI may contain a token or an
 * authorization code, so it is never logged.
 */
class MainActivity : ComponentActivity() {
    private val oauthRedirect = mutableStateOf<String?>(null)
    private val notificationAccess = mutableStateOf(false)

    override fun onResume() {
        super.onResume()
        notificationAccess.value = NotificationAccess.isGranted(
            this,
            PlaybackNotificationListener::class.java,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        val container = (application as AniPresenceApplication).container
        setContent {
            AniPresenceTheme {
                AniPresenceApp(
                    container = container,
                    notificationAccess = notificationAccess.value,
                    oauthRedirect = oauthRedirect.value,
                    onOAuthHandled = { oauthRedirect.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data?.toString() ?: return
        if (data.startsWith(OAUTH_PREFIX)) {
            oauthRedirect.value = data
        }
    }

    private companion object {
        const val OAUTH_PREFIX = "anipresence://oauth/"
    }
}
