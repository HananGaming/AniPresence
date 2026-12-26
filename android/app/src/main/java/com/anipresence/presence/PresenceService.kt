package com.anipresence.presence

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.content.ContextCompat
import com.anipresence.core.Analyzer
import com.anipresence.core.MediaKind
import com.anipresence.core.PlaybackEvent
import com.anipresence.data.SettingsStore
import com.anipresence.detection.PlaybackRepository
import com.anipresence.sync.MatchResolver
import com.anipresence.sync.MediaDbHelper
import com.anipresence.sync.SyncScheduler
import java.util.concurrent.Executors

/**
 * Foreground service (mediaPlayback type) hosting presence publishing and
 * anime matching/sync enqueueing while a session is playing. Detection
 * itself lives in the notification-listener service; this service only
 * runs while something is actually playing.
 */
class PresenceService : Service() {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private lateinit var facade: PresenceFacade
    private lateinit var settings: SettingsStore
    private lateinit var db: MediaDbHelper
    private lateinit var resolver: MatchResolver

    @Volatile
    private var lastMeaningfulKey: String? = null

    @Volatile
    private var lastHandledAtMs: Long = 0

    private val clearRunnable = Runnable {
        facade.clear()
        stopSelf()
    }

    private val playbackListener: (PlaybackEvent?) -> Unit = { event ->
        executor.execute { handle(event) }
    }

    override fun onCreate() {
        super.onCreate()
        facade = PresenceFacade(applicationContext)
        settings = SettingsStore(applicationContext)
        db = MediaDbHelper(applicationContext)
        resolver = MatchResolver(applicationContext)
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        PlaybackRepository.addListener(playbackListener)
        PlaybackRepository.current?.let { executor.execute { handle(it) } }
        return START_STICKY
    }

    override fun onDestroy() {
        PlaybackRepository.removeListener(playbackListener)
        main.removeCallbacks(clearRunnable)
        facade.clear()
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---- Event handling (background executor thread) ---------------------

    private fun handle(event: PlaybackEvent?) {
        if (event == null) {
            scheduleClear()
            return
        }
        // Ignore rapid-fire duplicate metadata republication.
        val now = System.currentTimeMillis()
        val key = event.meaningfulKey()
        if (key == lastMeaningfulKey && now - lastHandledAtMs < 5_000) return
        lastMeaningfulKey = key
        lastHandledAtMs = now
        main.removeCallbacks(clearRunnable)

        if (event.packageName == packageName) return
        if (settings.packageMode(event.packageName) == "ignore") {
            facade.clear()
            return
        }

        // First pass: classify + extract series/episode locally.
        val prelim = Analyzer.analyze(event)

        var mapping: com.anipresence.sync.MappingRecord? = null
        var confidence = 0.0
        var confirmed = false
        if (prelim.kind == MediaKind.ANIME && settings.syncEnabled) {
            val res = resolver.resolve(event, prelim.series)
            mapping = res.mapping
            confidence = res.confidence
            confirmed = res.userConfirmed
        }

        val currentProgress = when {
            mapping == null -> -1
            mapping.anilistId != 0L -> mapping.anilistProgress
            mapping.malId != 0L -> mapping.malProgress
            else -> -1
        }
        val analysis = if (mapping != null) {
            Analyzer.analyze(
                event,
                currentProviderProgress = currentProgress,
                matchConfidence = confidence,
                userConfirmed = confirmed,
                matchTitle = mapping.seriesTitle,
            )
        } else {
            prelim
        }

        // Presence toggles per kind.
        val presenceAllowed = when (analysis.kind) {
            MediaKind.MUSIC -> settings.musicPresenceEnabled
            MediaKind.VIDEO -> settings.genericVideoPresenceEnabled
            MediaKind.ANIME -> true
            MediaKind.UNKNOWN -> false
        }
        if (!presenceAllowed) {
            facade.clear()
            return
        }

        val req = buildRequest(event, analysis, mapping)
        if (req != null) facade.publish(req)
        updateNotification(event, analysis)

        // Sync enqueue (worker does the actual provider writes).
        if (analysis.shouldSync && settings.syncEnabled && mapping != null) {
            val progress = analysis.syncProgress ?: analysis.episode
            if (progress != null) {
                if (mapping.anilistId != 0L && progress > mapping.anilistProgress) {
                    db.enqueueSync("anilist", mapping.anilistId, progress)
                }
                if (mapping.malId != 0L && progress > mapping.malProgress) {
                    db.enqueueSync("mal", mapping.malId, progress)
                }
                SyncScheduler.enqueue(applicationContext)
            }
        }
    }

    private fun buildRequest(
        event: PlaybackEvent,
        analysis: com.anipresence.core.Analysis,
        mapping: com.anipresence.sync.MappingRecord?,
    ): PresenceRequest? {
        if (analysis.details.isBlank()) return null
        val type = when (analysis.kind) {
            MediaKind.MUSIC -> PresenceRequest.TYPE_LISTENING
            MediaKind.ANIME, MediaKind.VIDEO -> PresenceRequest.TYPE_WATCHING
            MediaKind.UNKNOWN -> return null
        }
        // Paused sessions show presence without ticking timestamps.
        var startSec = 0L
        var endSec = 0L
        if (event.isPlaying && event.durationMs > 0 && event.speed > 0f) {
            val nowSec = System.currentTimeMillis() / 1000
            val elapsedSec = (event.positionMs / event.speed / 1000).toLong()
            val durationSec = (event.durationMs / event.speed / 1000).toLong()
            startSec = (nowSec - elapsedSec).coerceAtLeast(0)
            endSec = startSec + durationSec
        }

        val primaryUrl = mapping?.anilistUrl?.ifBlank { null }
            ?: mapping?.malUrl?.ifBlank { null }
            ?: ""
        val largeImage = when {
            !mapping?.coverUrl.isNullOrBlank() -> mapping!!.coverUrl
            analysis.kind == MediaKind.MUSIC && event.artUri.startsWith("https://") ->
                event.artUri
            else -> ""
        }
        val buttons = mutableListOf<Pair<String, String>>()
        mapping?.anilistUrl?.takeIf { it.isNotBlank() }?.let { buttons += "AniList" to it }
        mapping?.malUrl?.takeIf { it.isNotBlank() }?.let { buttons += "MyAnimeList" to it }

        return PresenceRequest(
            type = type,
            name = "",
            details = Analyzer.truncateDiscord(analysis.details),
            state = Analyzer.truncateDiscord(analysis.state),
            startSeconds = startSec,
            endSeconds = endSec,
            largeImage = largeImage,
            largeText = Analyzer.truncateDiscord(analysis.details, 128),
            largeUrl = primaryUrl,
            smallImage = when {
                mapping?.anilistId?.let { it != 0L } == true -> "anilist"
                mapping?.malId?.let { it != 0L } == true -> "myanimelist"
                else -> ""
            },
            smallText = Analyzer.sourceLabel(event.packageName),
            smallUrl = primaryUrl,
            detailsUrl = primaryUrl,
            stateUrl = "",
            buttons = buttons.take(2),
        )
    }

    private fun scheduleClear() {
        main.removeCallbacks(clearRunnable)
        main.postDelayed(clearRunnable, CLEAR_GRACE_MS)
    }

    // ---- Foreground notification ------------------------------------------

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Media tracking", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    /** Keep the tracking notification in sync with what's actually playing. */
    private fun updateNotification(event: PlaybackEvent, analysis: com.anipresence.core.Analysis) {
        val title = analysis.details.ifBlank { event.displayTitle.ifBlank { event.title } }
        if (title.isBlank()) return
        val text = listOf(analysis.state, Analyzer.sourceLabel(event.packageName))
            .filter { it.isNotBlank() }
            .joinToString(" · ")
            .ifBlank { "Tracking media playback for presence & sync" }
        val n = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, n)
        }
    }

    private fun startForegroundCompat() {
        val n = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("AniPresence")
            .setContentText("Tracking media playback for presence & sync")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    companion object {
        private const val CHANNEL_ID = "anipresence_tracking"
        private const val NOTIF_ID = 1
        private const val CLEAR_GRACE_MS = 20_000L

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, PresenceService::class.java)
                )
            }
        }
    }
}
