package io.sshtogo.android.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import io.sshtogo.android.SshToGoApplication
import io.sshtogo.android.data.ThemeMode

private val DarkColors = darkColorScheme(
    primary = Color(0xFF4F68E0),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2A3363),
    onPrimaryContainer = Color(0xFFDFE4FF),
    secondaryContainer = Color(0xFF2A3363),
    onSecondaryContainer = Color(0xFFDFE4FF),
    background = Color(0xFF101115),
    onBackground = Color(0xFFF1F2F5),
    surface = Color(0xFF101115),
    onSurface = Color(0xFFF1F2F5),
    surfaceVariant = Color(0xFF212329),
    onSurfaceVariant = Color(0xFFA9ABB3),
    surfaceContainerLowest = Color(0xFF0B0C0F),
    surfaceContainerLow = Color(0xFF191A1F),
    surfaceContainer = Color(0xFF191A1F),
    surfaceContainerHigh = Color(0xFF212329),
    surfaceContainerHighest = Color(0xFF2A2C33),
    outline = Color(0xFF8D9099),
    outlineVariant = Color(0xFF2A2C33),
    error = Color(0xFFFF7B74),
    onError = Color(0xFF2B0503),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF3F57CC),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDFE4FF),
    onPrimaryContainer = Color(0xFF1F2C73),
    secondaryContainer = Color(0xFFDFE4FF),
    onSecondaryContainer = Color(0xFF1F2C73),
    background = Color(0xFFF6F6F8),
    onBackground = Color(0xFF191A1F),
    surface = Color(0xFFF6F6F8),
    onSurface = Color(0xFF191A1F),
    surfaceVariant = Color(0xFFE9EAEE),
    onSurfaceVariant = Color(0xFF565963),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFE9EAEE),
    surfaceContainerHighest = Color(0xFFDFE0E5),
    outline = Color(0xFF6C6F79),
    outlineVariant = Color(0xFFDCDDE2),
    error = Color(0xFFC4342B),
    onError = Color.White,
)

/** Colours Material has no slot for. */
class StatusColors(val waiting: Color, val ok: Color, val idle: Color, val link: Color)

private val DarkStatus = StatusColors(Color(0xFFECA83B), Color(0xFF4DBD7F), Color(0xFF8D9099), Color(0xFF9DADFF))
private val LightStatus = StatusColors(Color(0xFFA96800), Color(0xFF1E8A52), Color(0xFF7B7E88), Color(0xFF3F57CC))

private val LocalStatusColors = staticCompositionLocalOf { DarkStatus }

val statusColors: StatusColors
    @Composable get() = LocalStatusColors.current

@Composable
fun SshToGoTheme(content: @Composable () -> Unit) {
    val dark = when (SshToGoApplication.instance.prefs.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            // The system bars are transparent; their icons have to follow the
            // app's theme, which can differ from the phone's.
            val bars = WindowCompat.getInsetsController((view.context as Activity).window, view)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
    }
}
