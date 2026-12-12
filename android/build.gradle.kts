// Top-level build file for the AniPresence Android app.
//
// AGP 9.x provides built-in Kotlin support, so the Kotlin Android plugin is
// intentionally not applied. The Compose compiler plugin must match the
// built-in Kotlin compiler version (2.2.10 for this AGP line).
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
}
