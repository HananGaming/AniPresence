package com.anipresence.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.anipresence.R
import com.anipresence.ui.components.Panel
import com.anipresence.ui.components.ScreenColumn
import com.anipresence.ui.components.ScreenHeading
import com.anipresence.ui.components.StatusBadge

@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    onShowNormalizationPanelChange: (Boolean) -> Unit,
) {
    val switchDescription = stringResource(R.string.normalization_switch_description)

    ScreenColumn {
        ScreenHeading(
            eyebrow = stringResource(R.string.settings_kicker),
            title = stringResource(R.string.settings_title),
            description = stringResource(R.string.settings_intro),
        )
        Panel {
            Text(
                text = stringResource(R.string.settings_interface_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.show_normalization),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.show_normalization_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Switch(
                    checked = state.showNormalizationPanel,
                    onCheckedChange = onShowNormalizationPanelChange,
                    enabled = state.isLoaded && !state.isSaving,
                    modifier = Modifier.semantics {
                        contentDescription = switchDescription
                    },
                )
            }
            Text(
                text = stringResource(R.string.preference_saved_locally),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.saveFailed) {
                Text(
                    text = stringResource(R.string.preference_save_error),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Panel {
            Text(
                text = stringResource(R.string.settings_availability_title),
                style = MaterialTheme.typography.titleLarge,
            )
            AvailabilityRow(
                title = stringResource(R.string.playback_detection),
                status = stringResource(R.string.coming_soon),
            )
            AvailabilityRow(
                title = stringResource(R.string.anilist),
                status = stringResource(R.string.not_connected),
            )
            AvailabilityRow(
                title = stringResource(R.string.myanimelist),
                status = stringResource(R.string.not_connected),
            )
            AvailabilityRow(
                title = stringResource(R.string.discord),
                status = stringResource(R.string.not_connected),
            )
        }

        Panel {
            Text(
                text = stringResource(R.string.settings_about_title),
                style = MaterialTheme.typography.titleLarge,
            )
            AvailabilityRow(
                title = stringResource(R.string.settings_theme_row),
                status = stringResource(R.string.settings_theme_value),
            )
            Text(
                text = stringResource(R.string.settings_about_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AvailabilityRow(
    title: String,
    status: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.width(16.dp))
        StatusBadge(text = status)
    }
}
