package com.anipresence.feature.activity

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anipresence.AppContainer
import com.anipresence.R
import com.anipresence.data.account.Provider
import com.anipresence.data.anime.AnimeSummary
import com.anipresence.playback.DetectedMedia
import com.anipresence.playback.MediaKind
import com.anipresence.ui.components.Panel
import com.anipresence.ui.components.ScreenColumn
import com.anipresence.ui.components.ScreenHeading
import com.anipresence.ui.components.StatusBadge

@Composable
internal fun ActivityRoute(container: AppContainer) {
    val viewModel: ActivityViewModel = viewModel(
        factory = remember {
            ActivityViewModel.factory(
                playbackRepository = container.playbackRepository,
                correctionStore = container.correctionStore,
                trackingRepository = container.trackingRepository,
                accountRepository = container.accountRepository,
                syncCoordinator = container.syncCoordinator,
            )
        },
    )
    val state by viewModel.uiState.collectAsState()
    ActivityScreen(
        state = state,
        onProviderChange = viewModel::onProviderChange,
        onQueryChange = viewModel::onQueryChange,
        onSearch = viewModel::search,
        onSelect = viewModel::select,
        onTitleInputChange = viewModel::onTitleInputChange,
        onEpisodeInputChange = viewModel::onEpisodeInputChange,
        onSaveCorrection = viewModel::saveCorrection,
        onRemoveCorrection = viewModel::removeCorrection,
        onPushProgress = viewModel::pushProgress,
    )
}

@Composable
internal fun ActivityScreen(
    state: ActivityUiState,
    onProviderChange: (Provider) -> Unit,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    onSelect: (AnimeSummary) -> Unit,
    onTitleInputChange: (String) -> Unit,
    onEpisodeInputChange: (String) -> Unit,
    onSaveCorrection: () -> Unit,
    onRemoveCorrection: () -> Unit,
    onPushProgress: () -> Unit,
) {
    val context = LocalContext.current

    ScreenColumn {
        ScreenHeading(
            eyebrow = stringResource(R.string.activity_screen_kicker),
            title = stringResource(R.string.activity_title),
            description = stringResource(R.string.activity_screen_body),
        )

        Panel {
            Text(
                text = stringResource(R.string.detected_title),
                style = MaterialTheme.typography.titleLarge,
            )
            val detected = state.detected
            if (detected == null) {
                Text(
                    text = stringResource(R.string.activity_empty_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.notification_access_action))
                }
            } else {
                DetectedDetails(detected)
                OutlinedTextField(
                    value = state.titleInput,
                    onValueChange = onTitleInputChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(text = stringResource(R.string.correction_title_label)) },
                )
                OutlinedTextField(
                    value = state.episodeInput,
                    onValueChange = onEpisodeInputChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(text = stringResource(R.string.correction_episode_label)) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onRemoveCorrection,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.correction_remove_action))
                    }
                    Button(
                        onClick = onSaveCorrection,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.correction_save_action))
                    }
                }
            }
        }

        Panel {
            Text(
                text = stringResource(R.string.match_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Provider.entries.forEach { provider ->
                    FilterChip(
                        selected = state.provider == provider,
                        onClick = { onProviderChange(provider) },
                        label = {
                            Text(
                                text = stringResource(
                                    if (provider == Provider.AniList) {
                                        R.string.anilist
                                    } else {
                                        R.string.myanimelist
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            val connected = state.provider in state.connectedProviders
            if (!connected) {
                Text(
                    text = stringResource(R.string.match_not_connected),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            OutlinedTextField(
                value = state.query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = connected && !state.searching,
                label = { Text(text = stringResource(R.string.search_label)) },
            )
            Button(
                onClick = onSearch,
                enabled = connected && !state.searching && state.query.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.searching) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(text = stringResource(R.string.search_action))
            }

            state.results.forEach { anime ->
                SearchResultRow(
                    anime = anime,
                    selected = state.selected?.id == anime.id &&
                        state.selected?.provider == anime.provider,
                    onClick = { onSelect(anime) },
                )
            }
        }

        state.selected?.let { selected ->
            Panel {
                Text(
                    text = stringResource(R.string.selected_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = selected.title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(
                        R.string.selected_episodes,
                        selected.episodes?.toString()
                            ?: stringResource(R.string.episodes_unknown),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                selected.description?.let { description ->
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (state.loadingEntry) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    val entry = state.entry
                    Text(
                        text = if (entry == null) {
                            stringResource(R.string.entry_none)
                        } else {
                            stringResource(
                                R.string.entry_progress,
                                entry.progress,
                                entry.totalEpisodes?.toString()
                                    ?: stringResource(R.string.episodes_unknown),
                                entry.status,
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Button(
                    onClick = onPushProgress,
                    enabled = !state.busy && state.episodeInput.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.push_progress_action))
                }
                Text(
                    text = stringResource(R.string.push_progress_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        state.message?.let { message ->
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(messageText(message)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun DetectedDetails(detected: DetectedMedia) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = detected.title,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = buildString {
                    append(detected.appLabel)
                    detected.episode?.let { episode ->
                        append(" · ").append(stringResource(R.string.episode_short, episode))
                    }
                    detected.artist?.let { artist ->
                        append(" · ").append(artist)
                    }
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
    Text(
        text = stringResource(R.string.detected_raw_title, detected.rawTitle),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SearchResultRow(
    anime: AnimeSummary,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = anime.title,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(
                    R.string.selected_episodes,
                    anime.episodes?.toString() ?: stringResource(R.string.episodes_unknown),
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun messageText(message: ActivityMessage): Int = when (message) {
    ActivityMessage.SearchFailed -> R.string.activity_message_search_failed
    ActivityMessage.NoResults -> R.string.activity_message_no_results
    ActivityMessage.NeedsAuth -> R.string.activity_message_needs_auth
    ActivityMessage.RateLimited -> R.string.activity_message_rate_limited
    ActivityMessage.NetworkError -> R.string.activity_message_network
    ActivityMessage.EntryLoaded -> R.string.activity_message_entry_loaded
    ActivityMessage.ProgressQueued -> R.string.activity_message_progress_queued
    ActivityMessage.CorrectionSaved -> R.string.activity_message_correction_saved
    ActivityMessage.CorrectionRemoved -> R.string.activity_message_correction_removed
    ActivityMessage.NativeUnavailable -> R.string.activity_message_native_unavailable
}
