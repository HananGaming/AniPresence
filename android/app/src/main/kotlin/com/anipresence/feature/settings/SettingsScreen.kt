package com.anipresence.feature.settings

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anipresence.AppContainer
import com.anipresence.R
import com.anipresence.ui.components.Panel
import com.anipresence.ui.components.ScreenColumn
import com.anipresence.ui.components.ScreenHeading
import com.anipresence.ui.components.StatusBadge
import com.anipresence.ui.components.ToggleRow

@Composable
internal fun SettingsRoute(container: AppContainer) {
    val viewModel: SettingsViewModel = viewModel(
        factory = remember { SettingsViewModel.factory(container.preferences) },
    )
    val state by viewModel.uiState.collectAsState()
    SettingsScreen(
        state = state,
        onShowNormalizationPanelChange = viewModel::onShowNormalizationPanelChange,
        onDetectionEnabledChange = viewModel::onDetectionEnabledChange,
        onAutoSyncEnabledChange = viewModel::onAutoSyncEnabledChange,
        onAutoCompleteEnabledChange = viewModel::onAutoCompleteEnabledChange,
    )
}

@Composable
internal fun SettingsScreen(
    state: SettingsUiState,
    onShowNormalizationPanelChange: (Boolean) -> Unit,
    onDetectionEnabledChange: (Boolean) -> Unit,
    onAutoSyncEnabledChange: (Boolean) -> Unit,
    onAutoCompleteEnabledChange: (Boolean) -> Unit,
) {
    ScreenColumn {
        ScreenHeading(
            eyebrow = stringResource(R.string.settings_kicker),
            title = stringResource(R.string.settings_title),
            description = stringResource(R.string.settings_intro),
        )

        Panel {
            Text(
                text = stringResource(R.string.settings_detection_title),
                style = MaterialTheme.typography.titleLarge,
            )
            ToggleRow(
                title = stringResource(R.string.settings_detection_toggle),
                body = stringResource(R.string.settings_detection_toggle_body),
                checked = state.detectionEnabled,
                onCheckedChange = onDetectionEnabledChange,
                enabled = state.isLoaded && !state.isSaving,
            )
            ToggleRow(
                title = stringResource(R.string.settings_autosync_toggle),
                body = stringResource(R.string.settings_autosync_toggle_body),
                checked = state.autoSyncEnabled,
                onCheckedChange = onAutoSyncEnabledChange,
                enabled = state.isLoaded && !state.isSaving,
            )
            ToggleRow(
                title = stringResource(R.string.settings_autocomplete_toggle),
                body = stringResource(R.string.settings_autocomplete_toggle_body),
                checked = state.autoCompleteEnabled,
                onCheckedChange = onAutoCompleteEnabledChange,
                enabled = state.isLoaded && !state.isSaving,
            )
        }

        Panel {
            Text(
                text = stringResource(R.string.settings_interface_title),
                style = MaterialTheme.typography.titleLarge,
            )
            ToggleRow(
                title = stringResource(R.string.show_normalization),
                body = stringResource(R.string.show_normalization_body),
                checked = state.showNormalizationPanel,
                onCheckedChange = onShowNormalizationPanelChange,
                enabled = state.isLoaded && !state.isSaving,
                switchDescription = stringResource(R.string.normalization_switch_description),
            )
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
                text = stringResource(R.string.settings_about_title),
                style = MaterialTheme.typography.titleLarge,
            )
            AvailabilityRow(
                title = stringResource(R.string.settings_theme_row),
                status = stringResource(R.string.settings_theme_value),
            )
            AvailabilityRow(
                title = stringResource(R.string.settings_version_row),
                status = stringResource(R.string.settings_version_value),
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
