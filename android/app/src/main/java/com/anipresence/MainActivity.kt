package com.anipresence

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.anipresence.core.Analysis
import com.anipresence.core.Analyzer
import com.anipresence.core.MediaKind
import com.anipresence.core.PlaybackEvent
import com.anipresence.data.SettingsStore
import com.anipresence.detection.PlaybackRepository
import com.anipresence.presence.DiscordNative
import com.anipresence.sync.AniListClient
import com.anipresence.sync.MalClient
import com.anipresence.sync.TokenVault
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** Cloudflare Worker OAuth broker (worker/index.js). Client secrets live
 *  there, never in the APK; tokens return via the anipresence:// scheme. */
private const val WORKER_BASE_URL = "https://anipresence.farseen.workers.dev"

/**
 * Single-activity UI (framework views — no Compose dependency in this
 * build). Dark, logo-derived theme: header with the AniPresence mark and
 * a live indicator, a Discord presence preview (Discord itself can only
 * show one activity — the currently playing item), a "Now watching" list
 * with *every* active media session, plus presence/sync settings and
 * provider linking (AniList implicit / MAL PKCE deep-link returns).
 */
class MainActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var settings: SettingsStore
    private lateinit var vault: TokenVault

    // Containers rebuilt/populated by refresh passes.
    private lateinit var headerLive: TextView
    private lateinit var accessCard: LinearLayout
    private lateinit var presenceCard: LinearLayout
    private lateinit var nowTitle: TextView
    private lateinit var nowList: LinearLayout
    private val discordValueViews = HashMap<String, TextView>()
    private val accountValueViews = HashMap<String, TextView>()

    /** Live-updating bits (progress bars / clocks), keyed by session. */
    private data class DynRef(
        val event: PlaybackEvent,
        val bar: ProgressBar?,
        val timeText: TextView?,
    )
    private val dynRefs = HashMap<String, DynRef>()
    private var previewRef: DynRef? = null
    private var previewTimer: TextView? = null

    private val ticker = object : Runnable {
        override fun run() {
            tickDynamic()
            mainHandler.postDelayed(this, 1_000L)
        }
    }

    private val snapshotListener: (List<PlaybackEvent>) -> Unit = { events ->
        runOnUiThread {
            rebuildNowList(events)
            rebuildPresencePreview(events)
            refreshHeader(events)
        }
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
        PlaybackRepository.addSnapshotListener(snapshotListener)
        refreshAll()
        mainHandler.removeCallbacks(ticker)
        mainHandler.post(ticker)
    }

    override fun onPause() {
        PlaybackRepository.removeSnapshotListener(snapshotListener)
        mainHandler.removeCallbacks(ticker)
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

    // ---- Styling helpers ----------------------------------------------------

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun color(resId: Int): Int = ContextCompat.getColor(this, resId)

    private fun roundRect(fill: Int, stroke: Int? = null, radiusDp: Int = 20): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun text(
        value: String,
        sizeSp: Float,
        colorRes: Int = R.color.ap_text_primary,
        bold: Boolean = false,
    ): TextView = TextView(this).apply {
        text = value
        textSize = sizeSp
        setTextColor(color(colorRes))
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun sectionLabel(value: String): TextView = TextView(this).apply {
        text = value
        textSize = 12f
        typeface = Typeface.DEFAULT_BOLD
        setLetterSpacing(0.14f)
        setTextColor(color(R.color.ap_violet_light))
        setPadding(0, dp(20), 0, dp(10))
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = roundRect(color(R.color.ap_card), color(R.color.ap_card_stroke))
        setPadding(dp(18), dp(16), dp(18), dp(16))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { bottomMargin = dp(14) }
    }

    private fun pill(value: String, textColor: Int, bgColor: Int): TextView =
        TextView(this).apply {
            text = value
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor)
            background = roundRect(bgColor, radiusDp = 999)
            setPadding(dp(10), dp(4), dp(10), dp(5))
        }

    private fun primaryButton(value: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = value
            isAllCaps = false
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(R.color.ap_text_primary))
            background = roundRect(color(R.color.ap_violet), radiusDp = 14)
            setPadding(0, dp(6), 0, dp(6))
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }

    private fun connectButton(value: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = value
            isAllCaps = false
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(color(R.color.ap_text_primary))
            background = roundRect(color(R.color.ap_violet), radiusDp = 10)
            setPadding(dp(16), dp(2), dp(16), dp(2))
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }

    private fun statusDot(colorRes: Int): TextView = TextView(this).apply {
        text = "●"
        textSize = 10f
        setTextColor(color(colorRes))
        setPadding(0, 0, dp(8), 0)
    }

    private fun switchRow(
        label: String,
        get: () -> Boolean,
        onChanged: (Boolean) -> Unit,
    ): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val tv = text(label, 15f)
        tv.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        val sw = Switch(this).apply {
            isChecked = get()
            setOnCheckedChangeListener { _, v -> onChanged(v) }
        }
        row.addView(tv)
        row.addView(sw)
        return row
    }

    /** Label (muted, left) + value (right, coloured later) status row. */
    private fun statusRow(key: String, store: MutableMap<String, TextView>, label: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(5), 0, dp(5))
        }
        val labelView = text(label, 14f, R.color.ap_text_secondary)
        labelView.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        val valueView = text("…", 14f, bold = true).apply { gravity = Gravity.END }
        store[key] = valueView
        row.addView(labelView)
        row.addView(valueView)
        return row
    }

    // ---- Layout ---------------------------------------------------------------

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(color(R.color.ap_bg))
            setPadding(dp(20), dp(28), dp(20), dp(32))
        }

        // Header: logo, wordmark, live indicator.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_logo)
            layoutParams = LinearLayout.LayoutParams(dp(58), dp(58))
        }
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        titles.addView(text("AniPresence", 26f, bold = true))
        titles.addView(
            text("Anime sync + Discord presence", 13f, R.color.ap_text_secondary)
        )
        headerLive = pill("IDLE", color(R.color.ap_text_secondary), color(R.color.ap_card))
        header.addView(logo)
        header.addView(titles)
        header.addView(headerLive)
        root.addView(header)

        root.addView(text(
            "Detects what's playing across your apps, syncs anime progress " +
                "to AniList / MyAnimeList, and publishes it on Discord.",
            14f, R.color.ap_text_secondary,
        ).apply { setPadding(0, dp(16), 0, 0) })

        // Notification-access status / CTA.
        root.addView(sectionLabel("ACCESS"))
        accessCard = card()
        root.addView(accessCard)

        // Discord presence preview.
        root.addView(sectionLabel("LIVE PRESENCE"))
        presenceCard = card()
        root.addView(presenceCard)

        // Every active session.
        nowTitle = sectionLabel("NOW WATCHING")
        root.addView(nowTitle)
        nowList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(nowList)

        // Discord settings + diagnostics.
        root.addView(sectionLabel("DISCORD"))
        val discordCard = card()
        discordCard.addView(statusRow("installed", discordValueViews, "Discord app installed"))
        discordCard.addView(statusRow("sdk", discordValueViews, "Social SDK bundled"))
        discordCard.addView(statusRow("appid", discordValueViews, "App ID configured"))
        discordCard.addView(statusRow("bridge", discordValueViews, "Native bridge")
        )
        discordCard.addView(switchRow("Publish presence", { settings.presenceEnabled }) { v ->
            settings.presenceEnabled = v
            rebuildPresencePreview(PlaybackRepository.activeEvents())
        })
        discordCard.addView(switchRow("Music presence (Listening)", { settings.musicPresenceEnabled }) { v ->
            settings.musicPresenceEnabled = v
            rebuildPresencePreview(PlaybackRepository.activeEvents())
        })
        discordCard.addView(
            switchRow("Generic video presence (Watching)", { settings.genericVideoPresenceEnabled }) { v ->
                settings.genericVideoPresenceEnabled = v
                rebuildPresencePreview(PlaybackRepository.activeEvents())
            }
        )
        root.addView(discordCard)

        // List sync.
        root.addView(sectionLabel("LIST SYNC"))
        val syncCard = card()
        val anilistRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val anilistLabels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        anilistLabels.addView(text("AniList", 15f, bold = true))
        val anilistValue = text("…", 13f, R.color.ap_text_secondary)
        accountValueViews["anilist"] = anilistValue
        anilistLabels.addView(anilistValue)
        anilistRow.addView(anilistLabels)
        anilistRow.addView(connectButton("Connect") { connectAniList() })
        syncCard.addView(anilistRow)

        val malRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val malLabels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        malLabels.addView(text("MyAnimeList", 15f, bold = true))
        val malValue = text("…", 13f, R.color.ap_text_secondary)
        accountValueViews["mal"] = malValue
        malLabels.addView(malValue)
        malRow.addView(malLabels)
        malRow.addView(connectButton("Connect") { connectMal() })
        syncCard.addView(malRow)

        syncCard.addView(switchRow("Sync anime progress", { settings.syncEnabled }) { v ->
            settings.syncEnabled = v
        })
        syncCard.addView(text(
            "Login runs through the AniPresence Cloudflare Worker (OAuth broker): " +
                "client secrets stay server-side, tokens return to the app and are " +
                "stored in the Android Keystore. Provider apps must register the " +
                "Worker callback URLs — see docs/cloudflare-worker.md. Progress syncs " +
                "at ≥80% watched and never downgrades.",
            12f, R.color.ap_text_muted,
        ).apply { setPadding(0, dp(10), 0, 0) })
        root.addView(syncCard)

        root.addView(text(
            "AniPresence v${BuildConfig.VERSION_NAME} · Presence via the official " +
                "Discord Social SDK (unauthenticated RPC to the Discord app).",
            11f, R.color.ap_text_muted,
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        })

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(color(R.color.ap_bg))
        scroll.addView(root)
        return scroll
    }

    // ---- Refresh passes -------------------------------------------------------

    private fun refreshAll() {
        if (!::accessCard.isInitialized) return
        val events = PlaybackRepository.activeEvents()
        refreshHeader(events)
        rebuildAccessCard()
        rebuildPresencePreview(events)
        rebuildNowList(events)
        refreshStatusRows()
    }

    private fun refreshHeader(events: List<PlaybackEvent>) {
        if (!::headerLive.isInitialized) return
        val anyPlaying = events.any { it.isPlaying }
        headerLive.text = if (anyPlaying) "● LIVE" else "IDLE"
        headerLive.setTextColor(
            color(if (anyPlaying) R.color.ap_live_green else R.color.ap_text_muted)
        )
    }

    private fun rebuildAccessCard() {
        accessCard.removeAllViews()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (isNotificationAccessGranted()) {
            row.addView(statusDot(R.color.ap_live_green))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(text("Detection on", 15f, bold = true))
            col.addView(text("Reading media sessions from your apps", 13f, R.color.ap_text_secondary))
            row.addView(col)
            accessCard.addView(row)
        } else {
            row.addView(statusDot(R.color.ap_warn))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(text("Notification access needed", 15f, bold = true))
            col.addView(
                text(
                    "AniPresence can only see what's playing if you grant " +
                        "Notification access. Only media fields are read.",
                    13f, R.color.ap_text_secondary,
                )
            )
            row.addView(col)
            accessCard.addView(row)
            accessCard.addView(primaryButton("Grant notification access") {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
        }
    }

    // ---- "Now watching" list ----------------------------------------------------

    private fun rebuildNowList(events: List<PlaybackEvent>) {
        if (!::nowList.isInitialized) return
        nowList.removeAllViews()
        dynRefs.clear()
        val count = events.size
        nowTitle.text = if (count == 1) "NOW WATCHING — 1 ACTIVE" else "NOW WATCHING — $count ACTIVE"

        if (events.isEmpty()) {
            val empty = card()
            empty.addView(text("Nothing playing right now", 15f, bold = true))
            empty.addView(text(
                if (isNotificationAccessGranted()) {
                    "Play an episode or a track in any app and it will show up here automatically."
                } else {
                    "Grant notification access above, then play something — it will appear here."
                },
                13f, R.color.ap_text_secondary,
            ).apply { setPadding(0, dp(6), 0, 0) })
            nowList.addView(empty)
            return
        }
        events.forEach { event -> nowList.addView(sessionCard(event)) }
    }

    private fun sessionCard(event: PlaybackEvent): View {
        val analysis = Analyzer.analyze(event)
        val card = card()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Source-app icon tile (falls back to the AniPresence mark).
        val badge = ImageView(this).apply {
            val icon = appIcon(event.packageName)
            if (icon != null) {
                setImageDrawable(icon)
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(
                        v: View,
                        outline: android.graphics.Outline,
                    ) {
                        outline.setRoundRect(0, 0, v.width, v.height, dp(12).toFloat())
                    }
                }
            } else {
                setImageResource(R.drawable.ic_logo)
                background = roundRect(color(R.color.ap_bg), radiusDp = 12)
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
        }
        row.addView(badge)

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        // Headline hierarchy: anime name first, then episode; for music
        // the track first, then artist/album.
        val rawTitle = event.displayTitle.ifBlank { event.title }
        val (headline, subtitle) = when (analysis.kind) {
            MediaKind.ANIME -> {
                val name = analysis.series.ifBlank { rawTitle }
                    .ifBlank { analysis.details }
                    .ifBlank { "(unknown anime)" }
                val episodeLabel = analysis.episode?.let { "Episode $it" }.orEmpty()
                val detail = rawTitle.takeIf { it.isNotBlank() && it != name }
                name to listOfNotNull(
                    episodeLabel.takeIf { it.isNotBlank() },
                    detail,
                ).joinToString(" · ").ifBlank { analysis.state }
            }
            MediaKind.MUSIC -> {
                val name = rawTitle.ifBlank { analysis.details }.ifBlank { "(untitled track)" }
                val artistLine = listOf(event.artist, event.album)
                    .filter { it.isNotBlank() }
                    .joinToString(" — ")
                name to artistLine.ifBlank { analysis.state }
            }
            else -> {
                val name = rawTitle.ifBlank { analysis.details }.ifBlank { "(untitled)" }
                name to analysis.state
            }
        }
        val titleView = text(headline, 16f, bold = true).apply { maxLines = 2 }
        col.addView(titleView)
        if (subtitle.isNotBlank()) {
            col.addView(text(subtitle, 13f, R.color.ap_text_secondary).apply { maxLines = 1 })
        }

        val source = Analyzer.sourceLabel(event.packageName).ifBlank {
            appLabel(event.packageName)
        }
        val pillsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, 0)
        }
        pillsRow.addView(pill(
            kindLabel(analysis.kind),
            color(R.color.ap_text_primary),
            color(R.color.ap_violet),
        ))
        val statePill = pill(
            stateLabel(event),
            color(
                when (event.state) {
                    "playing" -> R.color.ap_live_green
                    "paused" -> R.color.ap_warn
                    else -> R.color.ap_violet_light
                }
            ),
            color(R.color.ap_bg),
        )
        statePill.layoutParams = LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }
        pillsRow.addView(statePill)
        if (source.isNotBlank()) {
            val sourcePill = pill(
                source,
                color(R.color.ap_text_secondary),
                color(R.color.ap_bg),
            )
            sourcePill.layoutParams =
                LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(8) }
            pillsRow.addView(sourcePill)
        }
        col.addView(pillsRow)
        row.addView(col)
        card.addView(row)

        // Progress + clocks (updated live by the ticker).
        var bar: ProgressBar? = null
        var timeText: TextView? = null
        if (event.durationMs > 0) {
            bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progressTintList =
                    ColorStateList.valueOf(color(R.color.ap_violet_light))
                progressBackgroundTintList =
                    ColorStateList.valueOf(color(R.color.ap_card_stroke))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(5),
                ).apply { topMargin = dp(14) }
            }
            card.addView(bar)
            timeText = text("", 12f, R.color.ap_text_muted).apply {
                setPadding(0, dp(6), 0, 0)
            }
            card.addView(timeText)
        }
        dynRefs[sessionKey(event)] = DynRef(event, bar, timeText)
        return card
    }

    private fun sessionKey(event: PlaybackEvent): String =
        "${event.packageName}|${event.source}"

    // ---- Discord presence preview -----------------------------------------------

    /** Mirrors the eligibility rules in PresenceService. */
    private fun presenceEligible(analysis: Analysis): Boolean {
        if (!settings.presenceEnabled) return false
        return when (analysis.kind) {
            MediaKind.ANIME -> true
            MediaKind.MUSIC -> settings.musicPresenceEnabled
            MediaKind.VIDEO -> settings.genericVideoPresenceEnabled
            MediaKind.UNKNOWN -> false
        }
    }

    private fun rebuildPresencePreview(events: List<PlaybackEvent>) {
        if (!::presenceCard.isInitialized) return
        presenceCard.removeAllViews()
        previewRef = null
        previewTimer = null

        // Discord can display exactly one activity: PresenceService
        // publishes the highest-priority eligible session.
        val chosen = events.firstOrNull { presenceEligible(Analyzer.analyze(it)) }
            ?: events.firstOrNull()
        if (chosen == null) {
            presenceCard.addView(text("Nothing to show yet", 15f, bold = true))
            presenceCard.addView(text(
                "When something plays, this preview shows exactly what appears " +
                    "on your Discord profile.",
                13f, R.color.ap_text_secondary,
            ).apply { setPadding(0, dp(6), 0, 0) })
            return
        }

        val analysis = Analyzer.analyze(chosen)
        val eligible = presenceEligible(analysis)
        val discordInstalled = isDiscordInstalled()

        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headRow.addView(statusDot(if (eligible) R.color.ap_live_green else R.color.ap_text_muted))
        val headTitle = text(
            when {
                !eligible -> "PRESENCE OFF FOR THIS ITEM"
                chosen.isPlaying -> "LIVE ON DISCORD"
                else -> "READY TO PUBLISH"
            },
            12f,
            if (eligible) R.color.ap_violet_light else R.color.ap_text_muted,
            bold = true,
        ).apply { setLetterSpacing(0.12f) }
        headTitle.layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        headRow.addView(headTitle)
        headRow.addView(pill(
            when (analysis.kind) {
                MediaKind.MUSIC -> "Listening"
                MediaKind.ANIME, MediaKind.VIDEO -> "Watching"
                MediaKind.UNKNOWN -> "—"
            },
            color(R.color.ap_text_primary),
            color(R.color.ap_violet),
        ))
        presenceCard.addView(headRow)

        val bodyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        val thumb = ImageView(this).apply {
            val icon = appIcon(chosen.packageName)
            if (icon != null) {
                setImageDrawable(icon)
                clipToOutline = true
                outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(
                        v: View,
                        outline: android.graphics.Outline,
                    ) {
                        outline.setRoundRect(0, 0, v.width, v.height, dp(14).toFloat())
                    }
                }
            } else {
                setImageResource(R.drawable.ic_logo)
                background = roundRect(color(R.color.ap_bg), radiusDp = 14)
                setPadding(dp(8), dp(8), dp(8), dp(8))
            }
            layoutParams = LinearLayout.LayoutParams(dp(62), dp(62))
        }
        bodyRow.addView(thumb)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
        }
        val details = analysis.details.ifBlank { chosen.displayTitle.ifBlank { chosen.title } }
        col.addView(text(details.ifBlank { "(untitled)" }, 16f, bold = true).apply { maxLines = 2 })
        if (analysis.state.isNotBlank()) {
            col.addView(text(analysis.state, 13f, R.color.ap_text_secondary).apply { maxLines = 1 })
        }
        val timer = text("", 12f, R.color.ap_text_muted).apply { setPadding(0, dp(4), 0, 0) }
        previewTimer = timer
        previewRef = DynRef(chosen, null, null)
        col.addView(timer)
        bodyRow.addView(col)
        presenceCard.addView(bodyRow)

        if (!eligible) {
            presenceCard.addView(text(
                if (!settings.presenceEnabled) {
                    "Presence is turned off above — toggle it on to publish."
                } else {
                    "This kind of media has presence turned off in settings."
                },
                12f, R.color.ap_warn,
            ).apply { setPadding(0, dp(12), 0, 0) })
        } else if (!discordInstalled) {
            presenceCard.addView(text(
                "Discord app not installed — presence needs it signed in on this device.",
                12f, R.color.ap_warn,
            ).apply { setPadding(0, dp(12), 0, 0) })
        } else if (!BuildConfig.HAS_DISCORD_SDK) {
            presenceCard.addView(text(
                "Discord SDK not bundled in this build — presence is unavailable.",
                12f, R.color.ap_warn,
            ).apply { setPadding(0, dp(12), 0, 0) })
        }

        presenceCard.addView(text(
            "Discord shows the top (playing) item here. Everything else " +
                "detected is listed under Now watching.",
            11f, R.color.ap_text_muted,
        ).apply { setPadding(0, dp(12), 0, 0) })
    }

    // ---- Status rows --------------------------------------------------------------

    private fun setValue(store: Map<String, TextView>, key: String, value: String, colorRes: Int) {
        val view = store[key] ?: return
        view.text = value
        view.setTextColor(color(colorRes))
    }

    private fun refreshStatusRows() {
        setValue(
            discordValueViews, "installed",
            if (isDiscordInstalled()) "Installed" else "Not found",
            if (isDiscordInstalled()) R.color.ap_live_green else R.color.ap_warn,
        )
        setValue(
            discordValueViews, "sdk",
            if (BuildConfig.HAS_DISCORD_SDK) "Bundled" else "Missing AAR",
            if (BuildConfig.HAS_DISCORD_SDK) R.color.ap_live_green else R.color.ap_warn,
        )
        setValue(
            discordValueViews, "appid",
            if (BuildConfig.DISCORD_APP_ID != 0L) "Configured" else "Not set",
            if (BuildConfig.DISCORD_APP_ID != 0L) R.color.ap_live_green else R.color.ap_warn,
        )
        setValue(
            discordValueViews, "bridge",
            if (DiscordNative.libraryLoaded) "Loaded" else "Failed to load",
            if (DiscordNative.libraryLoaded) R.color.ap_live_green else R.color.ap_warn,
        )

        val (anilistText, anilistColor) = accountState(
            "anilist", TokenVault.ANILIST_TOKEN,
        )
        setValue(accountValueViews, "anilist", anilistText, anilistColor)
        val (malText, malColor) = accountState(
            "mal", TokenVault.MAL_ACCESS_TOKEN,
        )
        setValue(accountValueViews, "mal", malText, malColor)
    }

    private fun accountState(provider: String, tokenKey: String): Pair<String, Int> {
        if (vault.get(tokenKey) != null) return "Connected ✓" to R.color.ap_live_green
        if (settings.needsReauth(provider)) {
            return "Expired — tap Connect to re-link" to R.color.ap_warn
        }
        return "Not connected" to R.color.ap_text_secondary
    }

    // ---- Live clocks ---------------------------------------------------------------

    private fun effectivePositionMs(event: PlaybackEvent, nowMs: Long): Long {
        if (!event.isPlaying || event.speed <= 0f) return event.positionMs.coerceAtLeast(0)
        val advanced = event.positionMs + ((nowMs - event.updatedAtMs) * event.speed).toLong()
        val clamped = advanced.coerceAtLeast(0)
        return if (event.durationMs > 0) clamped.coerceAtMost(event.durationMs) else clamped
    }

    private fun fmtTime(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val hours = totalSec / 3600
        val minutes = (totalSec % 3600) / 60
        val seconds = totalSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    private fun tickDynamic() {
        val now = System.currentTimeMillis()
        for (ref in dynRefs.values) {
            val event = ref.event
            val pos = effectivePositionMs(event, now)
            ref.bar?.progress = if (event.durationMs > 0) {
                (pos * 1000 / event.durationMs).toInt().coerceIn(0, 1000)
            } else 0
            ref.timeText?.text = if (event.durationMs > 0) {
                val pct = (pos * 100 / event.durationMs).toInt().coerceIn(0, 100)
                "${fmtTime(pos)} / ${fmtTime(event.durationMs)} · $pct%"
            } else {
                fmtTime(pos)
            }
        }
        val preview = previewRef
        val timer = previewTimer
        if (preview != null && timer != null) {
            val event = preview.event
            timer.text = when {
                !event.isPlaying -> "Paused"
                event.durationMs > 0 && event.speed > 0f -> {
                    val pos = effectivePositionMs(event, now)
                    "${fmtTime(pos)} elapsed · ${fmtTime(event.durationMs - pos)} left"
                }
                else -> "Playing now"
            }
        }
    }

    // ---- Small helpers -----------------------------------------------------------

    private fun kindLabel(kind: MediaKind): String = when (kind) {
        MediaKind.ANIME -> "ANIME"
        MediaKind.MUSIC -> "MUSIC"
        MediaKind.VIDEO -> "VIDEO"
        MediaKind.UNKNOWN -> "MEDIA"
    }

    private fun stateLabel(event: PlaybackEvent): String = when (event.state) {
        "playing" -> "Playing"
        "paused" -> "Paused"
        "buffering" -> "Buffering"
        else -> event.state.replaceFirstChar { it.titlecase(Locale.US) }
    }

    private fun appIcon(packageName: String): android.graphics.drawable.Drawable? =
        runCatching { packageManager.getApplicationIcon(packageName) }.getOrNull()

    private fun appLabel(packageName: String): String = try {
        val info = packageManager.getApplicationInfo(packageName, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (_: Throwable) {
        packageName.substringAfterLast('.')
    }

    private fun isDiscordInstalled(): Boolean = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo("com.discord", 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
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

    // ---- Provider linking -----------------------------------------------------------

    private fun openBrowser(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { toast("No browser available") }
    }

    private fun connectAniList() {
        // AniList 403s token exchange from Cloudflare egress, so its
        // official mobile flow is used instead: implicit grant straight
        // from AniList to anipresence://anilist-auth (no secret anywhere).
        // The AniList app must register that exact redirect URI.
        val id = BuildConfig.ANILIST_CLIENT_ID
        if (id.isBlank()) {
            toast("Set anilistClientId in android/gradle.properties first")
            return
        }
        openBrowser(AniListClient.authorizeUrl(id))
    }

    private fun connectMal() {
        // Same broker pattern; PKCE (plain) state/verifier are managed
        // server-side by the Worker for this flow.
        openBrowser("$WORKER_BASE_URL/auth/mal/start")
    }

    /** Query/fragment params of a deep link as a map (values URL-decoded). */
    private fun linkParams(data: Uri): Map<String, String> {
        fun parse(raw: String?): Map<String, String> =
            raw?.split("&")?.mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) null else part.substring(0, idx) to Uri.decode(part.substring(idx + 1))
            }?.toMap().orEmpty()
        return parse(data.fragment) + parse(data.encodedQuery)
    }

    private fun handleDeepLink(intent: Intent?) {
        val data: Uri = intent?.data ?: return
        when (data.host) {
            // Worker broker: tokens arrive in the fragment after the
            // server-side code exchange (anipresence://anilist-auth#...).
            "anilist-auth" -> {
                val params = linkParams(data)
                val token = params["access_token"]
                if (token.isNullOrBlank()) {
                    toast("AniList login failed (${params["error"] ?: "no token returned"})")
                    return
                }
                executor.execute {
                    try {
                        val viewer = AniListClient().viewer(token)
                        vault.put(TokenVault.ANILIST_TOKEN, token)
                        params["refresh_token"]?.takeIf { it.isNotBlank() }?.let {
                            vault.put(TokenVault.ANILIST_REFRESH_TOKEN, it)
                        }
                        settings.setNeedsReauth("anilist", false)
                        runOnUiThread {
                            toast("AniList connected as ${viewer.second}")
                            refreshAll()
                        }
                    } catch (t: Throwable) {
                        runOnUiThread { toast("AniList login failed: ${t.message}") }
                    }
                }
            }
            "mal-auth" -> {
                val params = linkParams(data)
                val accessToken = params["access_token"]
                if (!accessToken.isNullOrBlank()) {
                    // Worker broker flow (primary): tokens already exchanged.
                    vault.put(TokenVault.MAL_ACCESS_TOKEN, accessToken)
                    params["refresh_token"]?.takeIf { it.isNotBlank() }?.let {
                        vault.put(TokenVault.MAL_REFRESH_TOKEN, it)
                    }
                    val expiresIn = params["expires_in"]?.toLongOrNull() ?: 3600L
                    vault.put(
                        TokenVault.MAL_EXPIRY_EPOCH_SEC,
                        (System.currentTimeMillis() / 1000 + expiresIn).toString(),
                    )
                    settings.setNeedsReauth("mal", false)
                    toast("MyAnimeList connected")
                    refreshAll()
                    return
                }
                // Legacy direct flow (only if the MAL app is registered with
                // the anipresence://mal-auth redirect instead of the Worker):
                // exchange the code on-device with the PKCE verifier we kept.
                val code = data.getQueryParameter("code")
                val state = data.getQueryParameter("state")
                val expectedState = settings.malPkceState()
                val verifier = settings.malPkceVerifier()
                if (code.isNullOrBlank() || verifier.isNullOrBlank() || state != expectedState) {
                    toast("MAL login failed (${params["error"] ?: "bad or missing state/code"})")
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
                            refreshAll()
                        }
                    } catch (t: Throwable) {
                        runOnUiThread { toast("MAL login failed: ${t.message}") }
                    }
                }
            }
            "auth-error" -> {
                val params = linkParams(data)
                val provider = when (params["provider"]) {
                    "anilist" -> "AniList"
                    "mal" -> "MyAnimeList"
                    else -> "Login"
                }
                toast("$provider login failed or was cancelled — tap Connect to try again")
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
