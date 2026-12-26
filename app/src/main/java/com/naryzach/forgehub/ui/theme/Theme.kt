package com.naryzach.forgehub.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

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
    onError = Color.Black,
    errorContainer = Color(0xFF3C1618),
    onErrorContainer = Color(0xFFFFB3AD),
    surfaceContainerLowest = GitHubDarkBg,
    surfaceContainerLow = GitHubDarkSurface,
    surfaceContainer = GitHubDarkSurface,
    surfaceContainerHigh = Color(0xFF1C2128),
    surfaceContainerHighest = GitHubDarkSurfaceVariant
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
    onError = Color.White,
    errorContainer = Color(0xFFFFEBE9),
    onErrorContainer = Color(0xFF82071E),
    surfaceContainerLowest = GitHubLightBg,
    surfaceContainerLow = GitHubLightBg,
    surfaceContainer = GitHubLightSurface,
    surfaceContainerHigh = GitHubLightBg,
    surfaceContainerHighest = GitHubLightSurfaceVariant
)

/** The colors of "open", "merged", "closed" and "not final", readable on the background in use. */
val ColorScheme.open: Color get() = if (isDark) GitHubDarkGreen else GitHubLightGreen
val ColorScheme.merged: Color get() = if (isDark) GitHubDarkPurple else GitHubLightPurple
val ColorScheme.closed: Color get() = if (isDark) GitHubDarkRed else GitHubLightRed
val ColorScheme.notFinal: Color get() = if (isDark) GitHubDarkYellow else GitHubLightYellow
private val ColorScheme.isDark: Boolean get() = background.luminance() < 0.5f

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
