package com.anipresence.detection

import android.app.Notification
import android.content.ComponentName
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.anipresence.core.PlaybackEvent
import com.anipresence.presence.PresenceService

/**
 * Reads active media sessions (the Android equivalent of "media RPC"
 * checking). Requires the user to grant Notification access in system
 * Settings. Only media fields are read; notification *content* of
 * non-media notifications is never touched.
 *
 * Primary path: MediaSessionManager + MediaController callbacks.
 * Fallback path: media-style notifications for players without a usable
 * session.
 */
class MediaNotificationListenerService : NotificationListenerService() {

    private lateinit var sessionManager: MediaSessionManager
    private val controllers = LinkedHashMap<MediaSession.Token, MediaController>()
    private val callbacks = HashMap<MediaSession.Token, MediaController.Callback>()

    private val sessionsListener =
        MediaSessionManager.OnActiveSessionsChangedListener { list ->
            refreshSessions(list.orEmpty())
            publishAll()
        }

    override fun onCreate() {
        super.onCreate()
        sessionManager = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            sessionManager.addOnActiveSessionsChangedListener(
                sessionsListener, ComponentName(this, MediaNotificationListenerService::class.java)
            )
        } catch (t: Throwable) {
            // Notification access not (yet) granted; the system rebinds us
            // once the user enables it.
        }
        refreshSessions(currentSessions())
        publishAll()
    }

    override fun onListenerDisconnected() {
        try {
            sessionManager.removeOnActiveSessionsChangedListener(sessionsListener)
        } catch (_: Throwable) {
        }
        controllers.values.forEach { c ->
            callbacks[c.sessionToken]?.let { c.unregisterCallback(it) }
        }
        controllers.clear()
        callbacks.clear()
        super.onListenerDisconnected()
    }

    private fun currentSessions(): List<MediaController> = try {
        sessionManager.getActiveSessions(
            ComponentName(this, MediaNotificationListenerService::class.java)
        )
    } catch (t: Throwable) {
        emptyList()
    }

    private fun refreshSessions(list: List<MediaController>) {
        val activeTokens = list.map { it.sessionToken }.toSet()
        val removed = controllers.keys.filter { it !in activeTokens }
        removed.forEach { token ->
            controllers[token]?.let { c ->
                callbacks[token]?.let { c.unregisterCallback(it) }
                // Drop this session's slot so the UI stops listing it.
                c.packageName?.let { PlaybackRepository.removeForPackage(it, "media_session") }
            }
            controllers.remove(token)
            callbacks.remove(token)
        }
        val rebuilt = LinkedHashMap<MediaSession.Token, MediaController>()
        for (controller in list) {
            val token = controller.sessionToken
            rebuilt[token] = controller
            if (token !in callbacks) {
                val cb = object : MediaController.Callback() {
                    override fun onMetadataChanged(metadata: MediaMetadata?) = publishAll()
                    override fun onPlaybackStateChanged(state: PlaybackState?) = publishAll()
                }
                callbacks[token] = cb
                try {
                    controller.registerCallback(cb)
                } catch (_: Throwable) {
                }
            }
        }
        controllers.clear()
        controllers.putAll(rebuilt)
    }

    /**
     * Publish every live session (playing, buffering or paused) so the UI
     * can list all of them; stopped/idle sessions have their slot removed.
     * The repository derives the single "best" event for Discord presence.
     */
    private fun publishAll() {
        if (controllers.isEmpty()) {
            PlaybackRepository.clear()
            return
        }
        var anyPlaying = false
        for (controller in controllers.values) {
            val event = controller.toEvent() ?: continue
            if (event.title.isBlank() && event.displayTitle.isBlank()) continue
            if (event.state == "playing" || event.state == "paused" ||
                event.state == "buffering"
            ) {
                PlaybackRepository.publish(event)
                if (event.isPlaying) anyPlaying = true
            } else {
                PlaybackRepository.removeForPackage(event.packageName, "media_session")
            }
        }
        if (anyPlaying) PresenceService.start(applicationContext)
    }

    private fun MediaController.toEvent(): PlaybackEvent? {
        val meta = metadata ?: return null
        val ps = playbackState
        val stateName = when (ps?.state) {
            PlaybackState.STATE_PLAYING -> "playing"
            PlaybackState.STATE_PAUSED -> "paused"
            PlaybackState.STATE_BUFFERING -> "buffering"
            PlaybackState.STATE_STOPPED -> "stopped"
            else -> "none"
        }
        val duration = meta.getLong(MediaMetadata.METADATA_KEY_DURATION)
        return PlaybackEvent(
            packageName = packageName ?: "",
            title = meta.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
            displayTitle = meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).orEmpty(),
            artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            album = meta.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            mediaId = meta.getString(MediaMetadata.METADATA_KEY_MEDIA_ID).orEmpty(),
            artUri = meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI).orEmpty()
                .ifBlank { meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI).orEmpty() },
            durationMs = if (duration > 0) duration else -1,
            positionMs = ps?.position ?: 0,
            speed = ps?.playbackSpeed ?: 0f,
            state = stateName,
            updatedAtMs = ps?.lastPositionUpdateTime ?: System.currentTimeMillis(),
            source = "media_session",
        )
    }

    // ---- Notification fallback -------------------------------------------

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val b = sbn?.notification ?: return
        val extras = b.extras ?: return
        val isMedia = b.category == Notification.CATEGORY_TRANSPORT ||
            extras.getString(Notification.EXTRA_TEMPLATE)?.contains("MediaStyle") == true
        if (!isMedia) return
        val pkg = sbn.packageName ?: return
        // Prefer the session path when it already covers this package.
        if (PlaybackRepository.hasRecentEventForPackage(pkg, 10_000)) return
        val title = extras.getString(Notification.EXTRA_TITLE).orEmpty()
        if (title.isBlank()) return
        val text = extras.getString(Notification.EXTRA_TEXT).orEmpty()
        val subText = extras.getString(Notification.EXTRA_SUB_TEXT).orEmpty()
        PlaybackRepository.publish(
            PlaybackEvent(
                packageName = pkg,
                title = title,
                // Media notifications put "Artist — Album" style text in EXTRA_TEXT.
                artist = text,
                album = subText,
                durationMs = -1,
                state = "playing",
                source = "notification",
            )
        )
        PresenceService.start(applicationContext)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        if (controllers.values.none { it.packageName == pkg }) {
            PlaybackRepository.clearForPackage(pkg, source = "notification")
        }
    }
}
