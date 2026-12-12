package com.anipresence.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val AnimeViolet = Color(0xFFC3B4FF)
internal val AnimeCyan = Color(0xFF8FE3F2)
internal val AnimePink = Color(0xFFFFB4D2)
internal val AnimeInk = Color(0xFF090B16)
internal val AnimeSurface = Color(0xFF121625)

private val AniPresenceColors = darkColorScheme(
    primary = AnimeViolet,
    onPrimary = Color(0xFF2B1C55),
    primaryContainer = Color(0xFF332855),
    onPrimaryContainer = Color(0xFFE9E1FF),
    secondary = AnimeCyan,
    onSecondary = Color(0xFF10363D),
    secondaryContainer = Color(0xFF19363F),
    onSecondaryContainer = Color(0xFFC8F4FC),
    tertiary = AnimePink,
    onTertiary = Color(0xFF492337),
    tertiaryContainer = Color(0xFF48283A),
    onTertiaryContainer = Color(0xFFFFDDE8),
    background = AnimeInk,
    onBackground = Color(0xFFE7E7F2),
    surface = AnimeSurface,
    onSurface = Color(0xFFE7E7F2),
    surfaceVariant = Color(0xFF1D2133),
    onSurfaceVariant = Color(0xFFB7B9CC),
    outline = Color(0xFF555A73),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

private val AniPresenceTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 38.sp,
        lineHeight = 44.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.8.sp,
    ),
)

private val AniPresenceShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

/** A fixed dark brand theme keeps the anime-inspired palette consistent. */
@Composable
fun AniPresenceTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AniPresenceColors,
        typography = AniPresenceTypography,
        shapes = AniPresenceShapes,
        content = content,
    )
}
