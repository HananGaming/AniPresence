package com.anipresence

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.anipresence.core.RustTitleNormalizer
import com.anipresence.data.UserPreferencesRepository
import com.anipresence.ui.AniPresenceApp
import com.anipresence.ui.theme.AniPresenceTheme

/** Single-activity entry point for the native Compose application. */
class MainActivity : ComponentActivity() {
    private val titleNormalizer by lazy { RustTitleNormalizer() }
    private val preferencesRepository by lazy {
        UserPreferencesRepository(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AniPresenceTheme {
                AniPresenceApp(
                    titleNormalizer = titleNormalizer,
                    preferencesRepository = preferencesRepository,
                )
            }
        }
    }
}
