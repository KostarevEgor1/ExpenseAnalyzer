
package com.expenseanalyzer.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Color(0xFF176B5B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD4EEE5),
    onPrimaryContainer = Color(0xFF103D32),

    secondary = Color(0xFF4F635C),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE0ECE6),
    onSecondaryContainer = Color(0xFF253E34),

    tertiary = Color(0xFF466779),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFD8EAF4),
    onTertiaryContainer = Color(0xFF193847),

    background = Color(0xFFF7FAF8),
    onBackground = Color(0xFF19231F),

    surface = Color(0xFFF7FAF8),
    onSurface = Color(0xFF19231F),
    surfaceVariant = Color(0xFFE0E9E4),
    onSurfaceVariant = Color(0xFF4F635C),

    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5F2),
    surfaceContainer = Color(0xFFEAF1ED),
    surfaceContainerHigh = Color(0xFFE4ECE7),
    surfaceContainerHighest = Color(0xFFDDE7E1),

    outline = Color(0xFF82938A),
    outlineVariant = Color(0xFFCCD9D1),

    error = Color(0xFFBA3B3B),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF85D5C0),
    onPrimary = Color(0xFF00382D),
    primaryContainer = Color(0xFF155044),
    onPrimaryContainer = Color(0xFFB5F1DF),

    secondary = Color(0xFFB5CCC1),
    onSecondary = Color(0xFF20352C),
    secondaryContainer = Color(0xFF344C41),
    onSecondaryContainer = Color(0xFFD0E8DC),

    tertiary = Color(0xFFA8CDDF),
    onTertiary = Color(0xFF173746),
    tertiaryContainer = Color(0xFF2D4E5E),
    onTertiaryContainer = Color(0xFFD8EAF4),

    background = Color(0xFF101A16),
    onBackground = Color(0xFFE0EBE5),

    surface = Color(0xFF101A16),
    onSurface = Color(0xFFE0EBE5),
    surfaceVariant = Color(0xFF30423A),
    onSurfaceVariant = Color(0xFFB5C9BE),

    surfaceContainerLowest = Color(0xFF0B1410),
    surfaceContainerLow = Color(0xFF16221C),
    surfaceContainer = Color(0xFF1C2922),
    surfaceContainerHigh = Color(0xFF25332B),
    surfaceContainerHighest = Color(0xFF303F36),

    outline = Color(0xFF8DA398),
    outlineVariant = Color(0xFF405349),

    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

@Composable
fun ExpenseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        content = content,
    )
}
