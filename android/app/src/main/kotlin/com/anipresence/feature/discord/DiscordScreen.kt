package com.anipresence.feature.discord

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anipresence.AppContainer
import com.anipresence.R
import com.anipresence.presence.DiscordIpcClient
import com.anipresence.ui.components.Panel
import com.anipresence.ui.components.ScreenColumn
import com.anipresence.ui.components.ScreenHeading
import com.anipresence.ui.components.StatusBadge
import com.anipresence.ui.components.ToggleRow

@Composable
internal fun DiscordRoute(container: AppContainer) {
    val viewModel: DiscordViewModel = viewModel(
        factory = remember {
            DiscordViewModel.factory(
                preferences = container.preferences,
                core = container.rustCore,
                discord = container.discordIpcClient,
                playbackRepository = container.playbackRepository,
            )
        },
    )
    val state by viewModel.uiState.collectAsState()
    DiscordScreen(
        state = state,
        onPresenceEnabledChange = viewModel::onPresenceEnabledChange,
        onMusicEnabledChange = viewModel::onMusicEnabledChange,
        onAppIdChange = viewModel::onAppIdChange,
        onSocketPathChange = viewModel::onSocketPathChange,
        onConnect = viewModel::connect,
        onDisconnect = viewModel::disconnect,
    )
}

@Composable
internal fun DiscordScreen(
    state: DiscordUiState,
    onPresenceEnabledChange: (Boolean) -> Unit,
    onMusicEnabledChange: (Boolean) -> Unit,
    onAppIdChange: (String) -> Unit,
    onSocketPathChange: (String) -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    ScreenColumn {
        ScreenHeading(
            eyebrow = stringResource(R.string.discord_kicker),
            title = stringResource(R.string.discord_title),
            description = stringResource(R.string.discord_body),
        )

        Panel {
            Text(
                text = stringResource(R.string.discord_presence_title),
                style = MaterialTheme.typography.titleLarge,
            )
            ToggleRow(
                title = stringResource(R.string.discord_anime_presence),
                body = stringResource(R.string.discord_anime_presence_body),
                checked = state.presenceEnabled,
                onCheckedChange = onPresenceEnabledChange,
            )
            ToggleRow(
                title = stringResource(R.string.discord_music_presence),
                body = stringResource(R.string.discord_music_presence_body),
                checked = state.musicEnabled,
                onCheckedChange = onMusicEnabledChange,
            )
        }

        Panel {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.discord_connection_title),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(modifier = Modifier.width(12.dp))
                StatusBadge(
                    text = connectionLabel(state.connection),
                    highlighted = state.connection == DiscordIpcClient.State.Ready,
                )
            }
            OutlinedTextField(
                value = state.appId,
                onValueChange = onAppIdChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(text = stringResource(R.string.discord_app_id_label)) },
            )
            OutlinedTextField(
                value = state.socketPath,
                onValueChange = onSocketPathChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(text = stringResource(R.string.discord_socket_label)) },
            )
            Text(
                text = stringResource(R.string.discord_socket_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onConnect,
                    enabled = state.connection == DiscordIpcClient.State.Disconnected ||
                        state.connection is DiscordIpcClient.State.Failed,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.discord_connect_action))
                }
                OutlinedButton(
                    onClick = onDisconnect,
                    enabled = state.connection != DiscordIpcClient.State.Disconnected,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(text = stringResource(R.string.discord_disconnect_action))
                }
            }
            (state.connection as? DiscordIpcClient.State.Failed)?.let { failed ->
                Text(
                    text = failed.reason,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            state.configMessage?.let { message ->
                Text(
                    text = stringResource(
                        when (message) {
                            DiscordConfigMessage.MissingConfig ->
                                R.string.discord_connection_missing_config

                            DiscordConfigMessage.NativeUnavailable ->
                                R.string.discord_connection_native_unavailable
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Panel {
            Text(
                text = stringResource(R.string.discord_preview_title),
                style = MaterialTheme.typography.titleLarge,
            )
            val preview = state.preview
            when {
                state.detected == null -> Text(
                    text = stringResource(R.string.discord_preview_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                state.previewFailed -> Text(
                    text = stringResource(R.string.activity_message_native_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )

                state.previewDisabled -> Text(
                    text = stringResource(R.string.discord_preview_disabled),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                preview != null -> {
                    StatusBadge(
                        text = stringResource(R.string.discord_preview_badge),
                        highlighted = true,
                    )
                    PresenceCard(
                        details = preview.details,
                        state = preview.state,
                        source = state.detected.appLabel,
                    )
                }
            }
        }

        Panel {
            Text(
                text = stringResource(R.string.discord_platform_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.discord_platform_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Panel {
            Text(
                text = stringResource(R.string.discord_privacy_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.discord_privacy_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun connectionLabel(connection: DiscordIpcClient.State): String = stringResource(
    when (connection) {
        DiscordIpcClient.State.Disconnected -> R.string.discord_connection_disconnected
        DiscordIpcClient.State.Connecting -> R.string.discord_connection_connecting
        DiscordIpcClient.State.Ready -> R.string.discord_connection_ready
        is DiscordIpcClient.State.Failed -> R.string.discord_connection_failed
    },
)

@Composable
private fun PresenceCard(
    details: String,
    state: String?,
    source: String,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.discord_preview_app),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = details,
                style = MaterialTheme.typography.titleMedium,
            )
            if (state != null) {
                Text(
                    text = state,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Text(
                text = source,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
