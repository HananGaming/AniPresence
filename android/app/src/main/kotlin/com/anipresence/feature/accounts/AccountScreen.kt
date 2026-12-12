package com.anipresence.feature.accounts

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.anipresence.R
import com.anipresence.ui.components.Panel
import com.anipresence.ui.components.ScreenColumn
import com.anipresence.ui.components.ScreenHeading
import com.anipresence.ui.components.StatusBadge

internal enum class AccountProvider(@param:StringRes val displayNameResource: Int) {
    AniList(R.string.anilist),
    MyAnimeList(R.string.myanimelist),
}

@Composable
internal fun AccountScreen(provider: AccountProvider) {
    val providerName = stringResource(provider.displayNameResource)

    ScreenColumn {
        ScreenHeading(
            eyebrow = stringResource(R.string.account_kicker),
            title = stringResource(R.string.account_screen_title, providerName),
            description = stringResource(R.string.account_screen_body, providerName),
        )
        Panel {
            StatusBadge(text = stringResource(R.string.not_connected))
            Text(
                text = stringResource(R.string.account_connection_label),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.account_no_data_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.account_connect_action, providerName))
            }
        }
        Panel {
            Text(
                text = stringResource(R.string.account_privacy_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.account_privacy_body, providerName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
