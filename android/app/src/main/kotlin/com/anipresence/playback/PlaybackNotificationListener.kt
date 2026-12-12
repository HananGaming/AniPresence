package com.anipresence.playback

import android.app.Notification
import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.anipresence.AniPresenceApplication

/**
 * Observes the active media sessions and media notifications of other apps.
 *
 * Media sessions are the primary signal; notification extras are only used
 * when an app posts a media notification without a session. Nothing is stored
 * or sent anywhere here: raw metadata goes to [PlaybackRepository], which
 * parses it with the Rust core and publishes the current item.
 *
 * The service is bound by the system after the user grants notification
 * access; it does not run a foreground service, which keeps battery impact
 * low.
 */
class PlaybackNotificationListener : NotificationListenerService() {

    private val container: com.anipresence.AppContainer
        get() = (application as AniPresenceApplication).container

    private val repository: PlaybackRepository
        get() = container.playbackRepository

    private lateinit var sessionManager: MediaSessionManager

    private val componentName: ComponentName by lazy {
        ComponentName(this, PlaybackNotificationListener::class.java)
    }

    private val controllers = LinkedHashMap<String, MediaController>()

    private val controllerCallback = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = publishBest()

        override fun onPlaybackStateChanged(state: PlaybackState?) = publishBest()

        override fun onSessionDestroyed() {
            publishBest()
        }
    }

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { activeControllers ->
            updateControllers(activeControllers.orEmpty())
        }

    override fun onListenerConnected() {
        super.onListenerConnected()
        sessionManager = getSystemService(MediaSessionManager::class.java)
        try {
            sessionManager.addOnActiveSessionsChangedListener(sessionsListener, componentName)
        } catch (_: SecurityException) {
            return
        }
        updateControllers(safeActiveSessions())
    }

    override fun onListenerDisconnected() {
        cleanup()
        try {
            requestRebind(componentName)
        } catch (_: SecurityException) {
            // The user revoked access; nothing to rebind.
        }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val sbn = sbn ?: return
        if (sbn.packageName == packageName) return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        if (!isMediaNotification(notification, extras)) return
        // A media session token means the session listener already covers it.
        if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) return

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
            ?.toString()
            ?.trim()
            .orEmpty()
        if (title.isEmpty()) return
        val artist = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()

        repository.onMedia(
            PlaybackRepository.RawMedia(
                packageName = sbn.packageName,
                appLabel = appLabel(sbn.packageName),
                title = title,
                artist = artist,
                isPlaying = notification.flags and Notification.FLAG_ONGOING_EVENT != 0,
                kind = kindFor(sbn.packageName),
                source = PlaybackSource.Notification,
            ),
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val sbn = sbn ?: return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        if (isMediaNotification(notification, extras)) {
            repository.onMediaStopped(sbn.packageName)
        }
    }

    private fun safeActiveSessions(): List<MediaController> = try {
        sessionManager.getActiveSessions(componentName).orEmpty()
    } catch (_: SecurityException) {
        emptyList()
    }

    private fun updateControllers(active: List<MediaController>) {
        val seen = HashSet<String>()
        for (controller in active) {
            val token = controller.sessionToken
            val key = "${controller.packageName}#${System.identityHashCode(token)}"
            seen += key
            val existing = controllers[key]
            if (existing == null) {
                controller.registerCallback(controllerCallback, Handler(Looper.getMainLooper()))
                controllers[key] = controller
            } else if (existing.packageName != controller.packageName) {
                existing.unregisterCallback(controllerCallback)
                controller.registerCallback(controllerCallback, Handler(Looper.getMainLooper()))
                controllers[key] = controller
            }
        }
        val iterator = controllers.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (entry.key !in seen) {
                entry.value.unregisterCallback(controllerCallback)
                iterator.remove()
            }
        }
        publishBest()
    }

    private fun publishBest() {
        val playing = controllers.values.filter { controller ->
            controller.playbackState?.state == PlaybackState.STATE_PLAYING
        }
        val candidate = playing.maxByOrNull { controller ->
            controller.playbackState?.lastPositionUpdateTime ?: 0L
        } ?: controllers.values.maxByOrNull { controller ->
            controller.playbackState?.lastPositionUpdateTime ?: 0L
        } ?: return
        publish(candidate)
    }

    private fun publish(controller: MediaController) {
        val packageName = controller.packageName
        val state = controller.playbackState
        val metadata = controller.metadata
        if (state == null || metadata == null || state.state in STOPPED_STATES) {
            repository.onMediaStopped(packageName)
            return
        }
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            ?: return
        if (title.isBlank()) return
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        val duration = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION)
            .takeIf { it > 0 }

        repository.onMedia(
            PlaybackRepository.RawMedia(
                packageName = packageName,
                appLabel = appLabel(packageName),
                title = title,
                artist = artist,
                album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM),
                isPlaying = state.state == PlaybackState.STATE_PLAYING,
                positionMs = state.position.takeIf { it >= 0 },
                durationMs = duration,
                kind = kindFor(packageName),
                source = PlaybackSource.MediaSession,
            ),
        )
    }

    private fun cleanup() {
        controllers.values.forEach { controller ->
            controller.unregisterCallback(controllerCallback)
        }
        controllers.clear()
        if (::sessionManager.isInitialized) {
            try {
                sessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
            } catch (_: SecurityException) {
                // Access revoked.
            }
        }
    }

    private fun isMediaNotification(notification: Notification, extras: android.os.Bundle): Boolean =
        notification.category == Notification.CATEGORY_TRANSPORT ||
            extras.containsKey(Notification.EXTRA_MEDIA_SESSION) ||
            extras.containsKey(Notification.EXTRA_TITLE) &&
            extras.containsKey(Notification.EXTRA_TEXT) &&
            notification.flags and Notification.FLAG_ONGOING_EVENT != 0

    private fun kindFor(packageName: String): MediaKind =
        if (packageName in MUSIC_PACKAGES) MediaKind.Music else MediaKind.Video

    private fun appLabel(packageName: String): String = try {
        val info = packageManager.getApplicationInfo(packageName, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (_: Exception) {
        packageName
    }

    private companion object {
        val STOPPED_STATES = setOf(
            PlaybackState.STATE_STOPPED,
            PlaybackState.STATE_ERROR,
            PlaybackState.STATE_NONE,
        )

        /** Apps whose sessions are music rather than anime/video. */
        val MUSIC_PACKAGES = setOf(
            "com.google.android.apps.youtube.music",
            "com.spotify.music",
            "com.amazon.mp3",
            "deezer.android.app",
            "com.soundcloud.android",
        )
    }
}
