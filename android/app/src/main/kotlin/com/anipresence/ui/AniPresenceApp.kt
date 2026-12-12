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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.anipresence.AppContainer
import com.anipresence.R
import com.anipresence.data.account.Provider
import com.anipresence.data.account.OAuthUrls
import com.anipresence.feature.accounts.AccountRoute
import com.anipresence.feature.activity.ActivityRoute
import com.anipresence.feature.discord.DiscordRoute
import com.anipresence.feature.home.HomeRoute
import com.anipresence.feature.settings.SettingsRoute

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
    container: AppContainer,
    notificationAccess: Boolean = false,
    oauthRedirect: String? = null,
    onOAuthHandled: () -> Unit = {},
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = AppDestination.entries.firstOrNull { destination ->
        destination.route == backStackEntry?.destination?.route
    } ?: AppDestination.Home
    val redirectProvider = oauthRedirect?.let(OAuthUrls::providerFromRedirect)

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
                HomeRoute(
                    container = container,
                    notificationAccess = notificationAccess,
                    onNavigate = { destination ->
                        navController.navigate(destination.route) { launchSingleTop = true }
                    },
                )
            }
            composable(AppDestination.Activity.route) {
                ActivityRoute(container = container)
            }
            composable(AppDestination.AniList.route) {
                AccountRoute(
                    container = container,
                    provider = Provider.AniList,
                    oauthRedirect = oauthRedirect.takeIf { redirectProvider == Provider.AniList },
                    onOAuthHandled = onOAuthHandled,
                )
            }
            composable(AppDestination.MyAnimeList.route) {
                AccountRoute(
                    container = container,
                    provider = Provider.MyAnimeList,
                    oauthRedirect = oauthRedirect.takeIf {
                        redirectProvider == Provider.MyAnimeList
                    },
                    onOAuthHandled = onOAuthHandled,
                )
            }
            composable(AppDestination.Discord.route) {
                DiscordRoute(container = container)
            }
            composable(AppDestination.Settings.route) {
                SettingsRoute(container = container)
            }
        }
    }
}
