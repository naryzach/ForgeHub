package com.naryzach.forgehub.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = GitHubDarkBlue,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF1F3554),
    onPrimaryContainer = GitHubDarkBlue,
    secondary = GitHubDarkGreen,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF1C3A24),
    onSecondaryContainer = GitHubDarkGreen,
    background = GitHubDarkBg,
    onBackground = GitHubDarkText,
    surface = GitHubDarkSurface,
    onSurface = GitHubDarkText,
    surfaceVariant = GitHubDarkSurfaceVariant,
    onSurfaceVariant = GitHubDarkTextSecondary,
    outline = GitHubDarkOutline,
    outlineVariant = Color(0xFF262C36),
    error = GitHubDarkRed,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = GitHubLightBlue,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDF4FF),
    onPrimaryContainer = GitHubLightBlue,
    secondary = GitHubLightGreen,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDAFBE1),
    onSecondaryContainer = GitHubLightGreen,
    background = GitHubLightBg,
    onBackground = GitHubLightText,
    surface = GitHubLightSurface,
    onSurface = GitHubLightText,
    surfaceVariant = GitHubLightSurfaceVariant,
    onSurfaceVariant = GitHubLightTextSecondary,
    outline = GitHubLightOutline,
    outlineVariant = Color(0xFFE1E4E8),
    error = GitHubLightRed,
    onError = Color.White
)

@Composable
fun ForgeHubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        content = content
    )
}
