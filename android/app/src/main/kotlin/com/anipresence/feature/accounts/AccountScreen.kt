package com.anipresence.feature.accounts

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anipresence.AppContainer
import com.anipresence.R
import com.anipresence.data.account.Provider
import com.anipresence.ui.components.Panel
import com.anipresence.ui.components.ScreenColumn
import com.anipresence.ui.components.ScreenHeading
import com.anipresence.ui.components.StatusBadge

@Composable
internal fun AccountRoute(
    container: AppContainer,
    provider: Provider,
    oauthRedirect: String?,
    onOAuthHandled: () -> Unit,
) {
    val viewModel: AccountViewModel = viewModel(
        key = "account-${provider.id}",
        factory = remember(provider) {
            AccountViewModel.factory(provider, container.accountRepository, container.preferences)
        },
    )
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(state.launchUrl) {
        val url = state.launchUrl ?: return@LaunchedEffect
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        viewModel.onLaunchHandled()
    }
    LaunchedEffect(oauthRedirect) {
        val redirect = oauthRedirect ?: return@LaunchedEffect
        viewModel.handleRedirect(redirect)
        onOAuthHandled()
    }

    AccountScreen(
        provider = provider,
        state = state,
        onClientIdChange = viewModel::onClientIdChange,
        onSaveClientId = viewModel::saveClientId,
        onConnect = viewModel::connect,
        onDisconnect = viewModel::disconnect,
    )
}

@Composable
internal fun AccountScreen(
    provider: Provider,
    state: AccountUiState,
    onClientIdChange: (String) -> Unit,
    onSaveClientId: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    val context = LocalContext.current
    val providerName = stringResource(
        if (provider == Provider.AniList) R.string.anilist else R.string.myanimelist,
    )
    val redirectUri = if (provider == Provider.AniList) {
        "anipresence://oauth/anilist"
    } else {
        "anipresence://oauth/mal"
    }
    val developerUrl = if (provider == Provider.AniList) {
        "https://anilist.co/settings/developer"
    } else {
        "https://myanimelist.net/apiconfig"
    }

    ScreenColumn {
        ScreenHeading(
            eyebrow = stringResource(R.string.account_kicker),
            title = stringResource(R.string.account_screen_title, providerName),
            description = stringResource(R.string.account_screen_body, providerName),
        )

        Panel {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.account_connection_label),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                if (state.busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                }
                StatusBadge(
                    text = stringResource(
                        if (state.connected) R.string.status_connected else R.string.not_connected,
                    ),
                    highlighted = state.connected,
                )
            }

            if (state.connected) {
                Text(
                    text = stringResource(
                        R.string.account_connected_as,
                        state.userName.orEmpty(),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                OutlinedButton(
                    onClick = onDisconnect,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = stringResource(R.string.account_disconnect_action))
                }
            } else {
                Text(
                    text = stringResource(R.string.account_no_data_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = state.clientId,
                    onValueChange = onClientIdChange,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = state.clientIdLoaded && !state.busy,
                    singleLine = true,
                    label = { Text(text = stringResource(R.string.account_client_id_label)) },
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = onSaveClientId,
                        enabled = state.clientIdLoaded && !state.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.account_save_action))
                    }
                    Button(
                        onClick = onConnect,
                        enabled = state.clientIdLoaded && !state.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(text = stringResource(R.string.account_connect_action, providerName))
                    }
                }
            }

            state.message?.let { message ->
                Text(
                    text = stringResource(messageText(message)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (state.messageIsError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.secondary
                    },
                )
                if (state.messageIsError) {
                    state.messageDetail?.let { detail ->
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        Panel {
            Text(
                text = stringResource(R.string.account_setup_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.account_setup_body, providerName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = stringResource(R.string.account_redirect_label, redirectUri),
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedButton(
                onClick = {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(developerUrl)))
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.account_open_developer_action, providerName))
            }
            if (provider == Provider.MyAnimeList) {
                Text(
                    text = stringResource(R.string.account_mal_pkce_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Panel {
            Text(
                text = stringResource(R.string.account_privacy_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.account_privacy_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun messageText(message: AccountMessage): Int = when (message) {
    AccountMessage.Connected -> R.string.account_message_connected
    AccountMessage.Disconnected -> R.string.account_message_disconnected
    AccountMessage.ClientIdSaved -> R.string.account_message_client_saved
    AccountMessage.MissingClientId -> R.string.account_message_missing_client_id
    AccountMessage.AuthorizationFailed -> R.string.account_message_auth_failed
    AccountMessage.ProfileUnavailable -> R.string.account_message_profile_unavailable
}
