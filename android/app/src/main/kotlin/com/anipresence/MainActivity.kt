package com.anipresence

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.anipresence.ui.AniPresenceApp
import com.anipresence.ui.theme.AniPresenceTheme

/** Single-activity entry point for the native Compose application. */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as AniPresenceApplication).container
        setContent {
            AniPresenceTheme {
                AniPresenceApp(container = container)
            }
        }
    }
}
