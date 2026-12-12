package com.anipresence.feature.discord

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

@Composable
internal fun DiscordScreen() {
    ScreenColumn {
        ScreenHeading(
            eyebrow = stringResource(R.string.discord_kicker),
            title = stringResource(R.string.discord_title),
            description = stringResource(R.string.discord_body),
        )
        Panel {
            StatusBadge(text = stringResource(R.string.not_connected))
            Text(
                text = stringResource(R.string.discord_connection_label),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.discord_no_data_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.discord_action))
            }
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
