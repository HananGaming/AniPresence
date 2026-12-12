package com.anipresence.feature.activity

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
internal fun AnimeActivityScreen() {
    ScreenColumn {
        ScreenHeading(
            eyebrow = stringResource(R.string.activity_screen_kicker),
            title = stringResource(R.string.activity_empty_title),
            description = stringResource(R.string.activity_empty_body),
        )
        Panel {
            StatusBadge(
                text = stringResource(R.string.not_implemented),
                highlighted = true,
            )
            Text(
                text = stringResource(R.string.activity_pipeline_title),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(R.string.activity_pipeline_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                onClick = {},
                enabled = false,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(text = stringResource(R.string.playback_action))
            }
            Text(
                text = stringResource(R.string.activity_permission_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
