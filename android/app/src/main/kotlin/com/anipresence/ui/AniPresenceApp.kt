package com.anipresence.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.anipresence.R
import com.anipresence.core.RustTitleNormalizer
import com.anipresence.data.UserPreferencesRepository
import com.anipresence.feature.accounts.AccountProvider
import com.anipresence.feature.accounts.AccountScreen
import com.anipresence.feature.activity.AnimeActivityScreen
import com.anipresence.feature.discord.DiscordScreen
import com.anipresence.feature.home.HomeScreen
import com.anipresence.feature.home.HomeViewModel
import com.anipresence.feature.settings.SettingsScreen
import com.anipresence.feature.settings.SettingsViewModel

internal enum class AppDestination(
    val route: String,
    @param:StringRes val titleResource: Int,
) {
    Home("home", R.string.app_name),
    Activity("activity", R.string.activity_title),
    AniList("anilist", R.string.anilist),
    MyAnimeList("myanimelist", R.string.myanimelist),
    Discord("discord", R.string.discord),
    Settings("settings", R.string.settings_title),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AniPresenceApp(
    titleNormalizer: RustTitleNormalizer,
    preferencesRepository: UserPreferencesRepository,
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = AppDestination.entries.firstOrNull { destination ->
        destination.route == backStackEntry?.destination?.route
    } ?: AppDestination.Home

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (currentDestination != AppDestination.Home) {
                CenterAlignedTopAppBar(
                    title = {
                        Text(text = stringResource(currentDestination.titleResource))
                    },
                    navigationIcon = {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.nav_back),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppDestination.Home.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(AppDestination.Home.route) {
                val homeViewModel: HomeViewModel = viewModel(
                    factory = remember {
                        HomeViewModel.factory(titleNormalizer, preferencesRepository)
                    },
                )
                val state by homeViewModel.uiState.collectAsState()
                HomeScreen(
                    state = state,
                    onTitleInputChange = homeViewModel::onTitleInputChange,
                    onNormalize = homeViewModel::normalizeTitle,
                    onNavigate = { destination ->
                        navController.navigate(destination.route) {
                            launchSingleTop = true
                        }
                    },
                )
            }
            composable(AppDestination.Activity.route) {
                AnimeActivityScreen()
            }
            composable(AppDestination.AniList.route) {
                AccountScreen(provider = AccountProvider.AniList)
            }
            composable(AppDestination.MyAnimeList.route) {
                AccountScreen(provider = AccountProvider.MyAnimeList)
            }
            composable(AppDestination.Discord.route) {
                DiscordScreen()
            }
            composable(AppDestination.Settings.route) {
                val settingsViewModel: SettingsViewModel = viewModel(
                    factory = remember {
                        SettingsViewModel.factory(preferencesRepository)
                    },
                )
                val state by settingsViewModel.uiState.collectAsState()
                SettingsScreen(
                    state = state,
                    onShowNormalizationPanelChange =
                        settingsViewModel::onShowNormalizationPanelChange,
                )
            }
        }
    }
}
