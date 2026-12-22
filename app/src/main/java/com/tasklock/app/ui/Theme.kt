package com.tasklock.app.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BuildCircle
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.HourglassDisabled
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Timelapse
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.tasklock.app.data.ThemeChoice
import com.tasklock.app.domain.OccurrenceState

// Emerald on near-black green, after the reference design of version 1.2.1. Light keeps the same greens.
internal val LightColors = lightColorScheme(
    primary = Color(0xFF0E7A4C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC8F0DA),
    onPrimaryContainer = Color(0xFF00271A),
    secondary = Color(0xFF8A5A12),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFFE0B5),
    onSecondaryContainer = Color(0xFF2C1A00),
    tertiary = Color(0xFF2F6A5E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC9EEE4),
    onTertiaryContainer = Color(0xFF02201A),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF4F8F5),
    onBackground = Color(0xFF151D18),
    surface = Color(0xFFF4F8F5),
    onSurface = Color(0xFF151D18),
    surfaceVariant = Color(0xFFDCE6DF),
    onSurfaceVariant = Color(0xFF45524A),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFFFFFF),
    surfaceContainer = Color(0xFFEDF3EF),
    surfaceContainerHigh = Color(0xFFE5EDE8),
    surfaceContainerHighest = Color(0xFFDCE6DF),
    outline = Color(0xFF6E7D74),
    outlineVariant = Color(0xFFC9D6CE),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF2BD17E),
    onPrimary = Color(0xFF00301B),
    primaryContainer = Color(0xFF0F4A30),
    onPrimaryContainer = Color(0xFFB5F5D2),
    secondary = Color(0xFFF2A33A),
    onSecondary = Color(0xFF3A2300),
    secondaryContainer = Color(0xFF4A3212),
    onSecondaryContainer = Color(0xFFFFDDB0),
    tertiary = Color(0xFF7DD3C0),
    onTertiary = Color(0xFF00382F),
    tertiaryContainer = Color(0xFF134A3E),
    onTertiaryContainer = Color(0xFFC2F2E5),
    error = Color(0xFFF3B4B4),
    onError = Color(0xFF5C1212),
    errorContainer = Color(0xFF6E1F1F),
    onErrorContainer = Color(0xFFFFDAD8),
    background = Color(0xFF06120D),
    onBackground = Color(0xFFE6F2EA),
    surface = Color(0xFF06120D),
    onSurface = Color(0xFFE6F2EA),
    surfaceVariant = Color(0xFF1C3328),
    onSurfaceVariant = Color(0xFFA1BBAD),
    surfaceContainerLowest = Color(0xFF040B08),
    surfaceContainerLow = Color(0xFF0D1F17),
    surfaceContainer = Color(0xFF11271D),
    surfaceContainerHigh = Color(0xFF163024),
    surfaceContainerHighest = Color(0xFF1C3A2C),
    outline = Color(0xFF5E7A6B),
    outlineVariant = Color(0xFF1F3D2F),
)

private val AppTypography = Typography().run {
    copy(
        displaySmall = displaySmall.copy(fontWeight = FontWeight.Bold),
        headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

val LocalIsDark = staticCompositionLocalOf { false }

@Composable
fun TaskLockTheme(choice: ThemeChoice, content: @Composable () -> Unit) {
    val dark = when (choice) {
        ThemeChoice.SYSTEM -> isSystemInDarkTheme()
        ThemeChoice.LIGHT -> false
        ThemeChoice.DARK -> true
    }
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalIsDark provides dark) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, typography = AppTypography, shapes = AppShapes, content = content)
    }
}

/** Every state has its own colour and its own icon, so colour is never the only difference. */
data class StateLook(val container: Color, val content: Color, val icon: ImageVector)

@Composable
fun stateLook(state: OccurrenceState): StateLook {
    val colors = MaterialTheme.colorScheme
    val dark = LocalIsDark.current
    return when (state) {
        OccurrenceState.PENDING -> StateLook(colors.surfaceContainerHighest, colors.onSurfaceVariant, Icons.Rounded.Schedule)
        OccurrenceState.ACTIVE -> StateLook(colors.primaryContainer, colors.onPrimaryContainer, Icons.Rounded.Bolt)
        OccurrenceState.AWAITING_START -> StateLook(colors.primaryContainer, colors.onPrimaryContainer, Icons.Rounded.PlayArrow)
        OccurrenceState.OVERDUE -> StateLook(colors.secondaryContainer, colors.onSecondaryContainer, Icons.Rounded.Timelapse)
        OccurrenceState.EXPIRED -> StateLook(colors.surfaceContainerHighest, colors.onSurface, Icons.Rounded.HourglassDisabled)
        OccurrenceState.POSTPONED -> StateLook(colors.secondaryContainer, colors.onSecondaryContainer, Icons.Rounded.Snooze)
        OccurrenceState.COMPLETED -> StateLook(colors.primary.copy(alpha = 0.18f), colors.primary, Icons.Rounded.CheckCircle)
        OccurrenceState.SKIPPED ->
            if (dark) StateLook(Color(0xFF4A3B5C), Color(0xFFEADCFB), Icons.Rounded.FastForward)
            else StateLook(Color(0xFFE9DFF5), Color(0xFF3B2A52), Icons.Rounded.FastForward)
        OccurrenceState.MISSED -> StateLook(colors.errorContainer, colors.onErrorContainer, Icons.Rounded.Cancel)
        OccurrenceState.EMERGENCY_INTERRUPTED ->
            if (dark) StateLook(Color(0xFF6B3410), Color(0xFFFFDCC7), Icons.Rounded.HealthAndSafety)
            else StateLook(Color(0xFFFFDCC7), Color(0xFF4A1F00), Icons.Rounded.HealthAndSafety)
        OccurrenceState.TECHNICAL_FAILURE -> StateLook(colors.surfaceVariant, colors.onSurfaceVariant, Icons.Rounded.BuildCircle)
    }
}
