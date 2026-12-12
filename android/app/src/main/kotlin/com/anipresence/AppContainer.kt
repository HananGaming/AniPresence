package com.anipresence

import android.content.Context
import com.anipresence.core.RustCore
import com.anipresence.core.RustTitleNormalizer
import com.anipresence.data.UserPreferencesRepository
import com.anipresence.data.account.AccountRepository
import com.anipresence.data.account.AuthRepository
import com.anipresence.data.account.SecureTokenStore
import com.anipresence.data.anilist.AniListClient
import com.anipresence.data.anime.TrackingRepository
import com.anipresence.data.correction.CorrectionStore
import com.anipresence.data.mal.MalClient
import com.anipresence.data.net.HttpJsonClient
import com.anipresence.playback.PlaybackRepository
import com.anipresence.presence.DiscordIpcClient
import com.anipresence.presence.PresenceManager
import com.anipresence.sync.PendingUpdateStore
import com.anipresence.sync.SyncCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency container for the single-activity app.
 *
 * Deliberately framework-free: no dependency-injection library is needed for
 * this graph, and every dependency has exactly one implementation.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val http: HttpJsonClient = HttpJsonClient()
    val preferences: UserPreferencesRepository = UserPreferencesRepository(appContext)
    private val tokenStore: SecureTokenStore = SecureTokenStore(appContext)
    val authRepository: AuthRepository = AuthRepository(preferences, tokenStore, http)

    private val anilistClient: AniListClient = AniListClient(http)
    private val malClient: MalClient = MalClient(http)

    val accountRepository: AccountRepository =
        AccountRepository(authRepository, anilistClient, malClient)

    val rustCore: RustCore = RustCore()
    val titleNormalizer: RustTitleNormalizer = RustTitleNormalizer()
    val trackingRepository: TrackingRepository =
        TrackingRepository(authRepository, anilistClient, malClient, rustCore)

    /** Process-lifetime scope for detection and sync work. */
    val applicationScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val correctionStore: CorrectionStore = CorrectionStore(appContext)

    val playbackRepository: PlaybackRepository =
        PlaybackRepository(rustCore, applicationScope, correctionStore, preferences)

    val pendingUpdateStore: PendingUpdateStore = PendingUpdateStore(appContext)

    val discordIpcClient: DiscordIpcClient = DiscordIpcClient()

    val presenceManager: PresenceManager = PresenceManager(
        playbackRepository = playbackRepository,
        preferences = preferences,
        discord = discordIpcClient,
        core = rustCore,
        scope = applicationScope,
    )

    val syncCoordinator: SyncCoordinator = SyncCoordinator(
        queue = pendingUpdateStore,
        tracking = trackingRepository,
        auth = authRepository,
        preferences = preferences,
        scope = applicationScope,
    )
}
