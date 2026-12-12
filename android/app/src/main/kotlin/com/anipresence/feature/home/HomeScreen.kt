package com.anipresence.feature.home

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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.anipresence.R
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
internal fun HomeScreen(
    state: HomeUiState,
    onTitleInputChange: (String) -> Unit,
    onNormalize: () -> Unit,
    onNavigate: (AppDestination) -> Unit,
) {
    ScreenColumn {
        HomeHero()

        SectionTitle(text = stringResource(R.string.overview_title))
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
                StatusBadge(text = stringResource(R.string.coming_soon), highlighted = true)
            }
            Text(
                text = stringResource(R.string.playback_status_body),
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
        }

        DestinationCard(
            title = stringResource(R.string.activity_title),
            description = stringResource(R.string.activity_card_body),
            status = stringResource(R.string.coming_soon),
            icon = Icons.Filled.PlayArrow,
            onClick = { onNavigate(AppDestination.Activity) },
        )

        SectionTitle(text = stringResource(R.string.connections_title))
        DestinationCard(
            title = stringResource(R.string.anilist),
            description = stringResource(
                R.string.integration_card_body,
                stringResource(R.string.anilist),
            ),
            status = stringResource(R.string.not_connected),
            icon = Icons.Filled.AccountCircle,
            onClick = { onNavigate(AppDestination.AniList) },
        )
        DestinationCard(
            title = stringResource(R.string.myanimelist),
            description = stringResource(
                R.string.integration_card_body,
                stringResource(R.string.myanimelist),
            ),
            status = stringResource(R.string.not_connected),
            icon = Icons.Filled.Person,
            onClick = { onNavigate(AppDestination.MyAnimeList) },
        )
        DestinationCard(
            title = stringResource(R.string.discord),
            description = stringResource(R.string.discord_card_body),
            status = stringResource(R.string.not_connected),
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
