package com.anipresence.feature.home

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anipresence.AppContainer
import com.anipresence.R
import com.anipresence.data.account.Provider
import com.anipresence.playback.DetectedMedia
import com.anipresence.playback.MediaKind
import com.anipresence.sync.SyncState
import com.anipresence.ui.AppDestination
import com.anipresence.ui.components.DestinationCard
import com.anipresence.ui.components.Panel
import com.anipresence.ui.components.ScreenColumn
import com.anipresence.ui.components.SectionTitle
import com.anipresence.ui.components.StatusBadge
import com.anipresence.ui.theme.AnimeCyan
import com.anipresence.ui.theme.AnimePink
import com.anipresence.ui.theme.AnimeViolet

@Composable
internal fun HomeRoute(
    container: AppContainer,
    notificationAccess: Boolean,
    onNavigate: (AppDestination) -> Unit,
) {
    val viewModel: HomeViewModel = viewModel(
        factory = remember {
            HomeViewModel.factory(
                titleNormalizer = container.titleNormalizer,
                preferencesRepository = container.preferences,
                playbackRepository = container.playbackRepository,
                accountRepository = container.accountRepository,
                syncCoordinator = container.syncCoordinator,
            )
        },
    )
    val state by viewModel.uiState.collectAsState()
    HomeScreen(
        state = state,
        notificationAccess = notificationAccess,
        onTitleInputChange = viewModel::onTitleInputChange,
        onNormalize = viewModel::normalizeTitle,
        onSyncNow = viewModel::syncNow,
        onNavigate = onNavigate,
    )
}

@Composable
internal fun HomeScreen(
    state: HomeUiState,
    notificationAccess: Boolean,
    onTitleInputChange: (String) -> Unit,
    onNormalize: () -> Unit,
    onSyncNow: () -> Unit,
    onNavigate: (AppDestination) -> Unit,
) {
    val context = LocalContext.current

    ScreenColumn {
        HomeHero()

        SectionTitle(text = stringResource(R.string.overview_title))
        DetectionPanel(
            notificationAccess = notificationAccess,
            detected = state.detected,
            onOpenActivity = { onNavigate(AppDestination.Activity) },
            onOpenSettings = {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            },
        )
        SyncPanel(
            state = state,
            onSyncNow = onSyncNow,
        )

        SectionTitle(text = stringResource(R.string.connections_title))
        ProviderCard(
            provider = Provider.AniList,
            state = state,
            onClick = { onNavigate(AppDestination.AniList) },
        )
        ProviderCard(
            provider = Provider.MyAnimeList,
            state = state,
            onClick = { onNavigate(AppDestination.MyAnimeList) },
        )
        DestinationCard(
            title = stringResource(R.string.discord),
            description = stringResource(R.string.discord_card_body),
            status = stringResource(
                if (state.discordPresenceEnabled || state.musicPresenceEnabled) {
                    R.string.status_enabled
                } else {
                    R.string.status_disabled
                },
            ),
            icon = Icons.AutoMirrored.Filled.Send,
            onClick = { onNavigate(AppDestination.Discord) },
        )
        DestinationCard(
            title = stringResource(R.string.settings_title),
            description = stringResource(R.string.settings_card_body),
            status = stringResource(R.string.status_local),
            icon = Icons.Filled.Settings,
            onClick = { onNavigate(AppDestination.Settings) },
        )

        if (state.showNormalizationPanel) {
            SectionTitle(text = stringResource(R.string.rust_lab))
            NormalizationPanel(
                state = state,
                onTitleInputChange = onTitleInputChange,
                onNormalize = onNormalize,
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun DetectionPanel(
    notificationAccess: Boolean,
    detected: DetectedMedia?,
    onOpenActivity: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.playback_detection),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.width(12.dp))
            StatusBadge(
                text = stringResource(
                    when {
                        notificationAccess && detected != null -> R.string.status_active
                        notificationAccess -> R.string.status_waiting
                        else -> R.string.status_permission_needed
                    },
                ),
                highlighted = notificationAccess,
            )
        }

        if (!notificationAccess) {
            Text(
                text = stringResource(R.string.notification_access_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) {
                Text(text = stringResource(R.string.notification_access_action))
            }
        } else if (detected == null) {
            Text(
                text = stringResource(R.string.detection_waiting_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            DetectedSummary(detected)
            OutlinedButton(onClick = onOpenActivity, modifier = Modifier.fillMaxWidth()) {
                Text(text = stringResource(R.string.open_activity_action))
            }
        }
    }
}

@Composable
private fun DetectedSummary(detected: DetectedMedia) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = detected.title,
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = buildString {
                append(detected.appLabel)
                detected.episode?.let { append(" · ").append(stringResource(R.string.episode_short, it)) }
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    StatusBadge(
        text = stringResource(
            when {
                !detected.isPlaying -> R.string.status_paused
                detected.kind == MediaKind.Music -> R.string.status_music
                else -> R.string.status_playing
            },
        ),
        highlighted = detected.isPlaying,
    )
}

@Composable
private fun SyncPanel(
    state: HomeUiState,
    onSyncNow: () -> Unit,
) {
    val connectedCount = state.accounts.values.count { it.connected }
    Panel {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.sync_title),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.width(12.dp))
            StatusBadge(
                text = stringResource(
                    if (connectedCount > 0) R.string.status_ready else R.string.not_connected,
                ),
                highlighted = connectedCount > 0,
            )
        }
        Text(
            text = stringResource(R.string.sync_summary, connectedCount, state.pendingSyncs),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = syncStateLabel(state.syncState),
            style = MaterialTheme.typography.bodyMedium,
        )
        Button(
            onClick = onSyncNow,
            enabled = state.pendingSyncs > 0 || connectedCount > 0,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(text = stringResource(R.string.sync_now_action))
        }
    }
}

@Composable
private fun syncStateLabel(syncState: SyncState): String = when (syncState) {
    SyncState.Idle -> stringResource(R.string.sync_state_idle)
    SyncState.Running -> stringResource(R.string.sync_state_running)
    is SyncState.Finished -> when {
        syncState.needsAuth -> stringResource(R.string.sync_state_needs_auth)
        syncState.remaining > 0 -> stringResource(
            R.string.sync_state_remaining,
            syncState.synced,
            syncState.remaining,
        )

        else -> stringResource(R.string.sync_state_done, syncState.synced)
    }
}

@Composable
private fun ProviderCard(
    provider: Provider,
    state: HomeUiState,
    onClick: () -> Unit,
) {
    val account = state.accounts[provider]
    val name = stringResource(
        if (provider == Provider.AniList) R.string.anilist else R.string.myanimelist,
    )
    DestinationCard(
        title = name,
        description = if (account?.connected == true) {
            stringResource(R.string.account_connected_as, account.userName.orEmpty())
        } else {
            stringResource(R.string.integration_card_body, name)
        },
        status = stringResource(
            if (account?.connected == true) R.string.status_connected else R.string.not_connected,
        ),
        icon = if (provider == Provider.AniList) {
            Icons.Filled.AccountCircle
        } else {
            Icons.Filled.Person
        },
        onClick = onClick,
    )
}

@Composable
private fun HomeHero() {
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
    ) {
        Box(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.secondaryContainer,
                        ),
                    ),
                )
                .padding(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AniPresenceMark()
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.displaySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = stringResource(R.string.home_kicker),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    text = stringResource(R.string.home_tagline),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    text = stringResource(R.string.home_foundation_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                StatusBadge(
                    text = stringResource(R.string.foundation_badge),
                    highlighted = true,
                )
            }
        }
    }
}

@Composable
private fun AniPresenceMark() {
    Box(
        modifier = Modifier
            .size(68.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(AnimeViolet, AnimeCyan),
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.PlayArrow,
            contentDescription = stringResource(R.string.app_logo_description),
            modifier = Modifier.size(42.dp),
            tint = MaterialTheme.colorScheme.onPrimary,
        )
        Icon(
            imageVector = Icons.Filled.Star,
            contentDescription = null,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(15.dp),
            tint = AnimePink,
        )
    }
}

@Composable
private fun NormalizationPanel(
    state: HomeUiState,
    onTitleInputChange: (String) -> Unit,
    onNormalize: () -> Unit,
) {
    val isLoading = state.normalization is NormalizationUiState.Loading

    Panel {
        Text(
            text = stringResource(R.string.normalization_title),
            style = MaterialTheme.typography.titleLarge,
        )
        StatusBadge(
            text = stringResource(
                if (state.nativeLibraryAvailable) {
                    R.string.rust_connected
                } else {
                    R.string.rust_unavailable
                },
            ),
            highlighted = state.nativeLibraryAvailable,
        )
        Text(
            text = stringResource(R.string.normalization_body),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = state.titleInput,
            onValueChange = onTitleInputChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !isLoading,
            label = { Text(text = stringResource(R.string.title_hint)) },
            minLines = 2,
            maxLines = 4,
        )
        Button(
            onClick = onNormalize,
            enabled = state.nativeLibraryAvailable && !isLoading,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = LocalContentColor.current,
                )
                Spacer(modifier = Modifier.width(8.dp))
            }
            Text(
                text = stringResource(
                    if (isLoading) R.string.normalizing else R.string.normalize,
                ),
            )
        }

        when (val normalization = state.normalization) {
            NormalizationUiState.Idle -> {
                if (!state.nativeLibraryAvailable) {
                    NativeUnavailableMessage()
                }
            }

            NormalizationUiState.Loading -> Text(
                text = stringResource(R.string.native_loading_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            is NormalizationUiState.Success -> NormalizedResult(normalization.title)
            NormalizationUiState.Unavailable -> NativeUnavailableMessage()
            NormalizationUiState.Error -> StatusMessage(
                text = stringResource(R.string.native_error_body),
                isError = true,
            )
        }
    }
}

@Composable
private fun NormalizedResult(title: String) {
    val displayedTitle = if (title.isEmpty()) {
        stringResource(R.string.empty_normalization_result)
    } else {
        title
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = stringResource(R.string.result_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            SelectionContainer {
                Text(
                    text = displayedTitle,
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Normal,
                    ),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            if (title.isEmpty()) {
                Text(
                    text = stringResource(R.string.normalization_empty_explanation),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}

@Composable
private fun NativeUnavailableMessage() {
    StatusMessage(
        text = stringResource(R.string.native_unavailable_body),
        isError = false,
    )
}

@Composable
private fun StatusMessage(
    text: String,
    isError: Boolean,
) {
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.10f)
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
    ) {
        Row(modifier = Modifier.padding(16.dp)) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = contentColor,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = contentColor,
            )
        }
    }
}
