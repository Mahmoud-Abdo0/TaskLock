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

// Leaf greens, earth tones and warm neutrals, to match the plant on the home screen.
internal val LightColors = lightColorScheme(
    primary = Color(0xFF2F6B3C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCFE8CB),
    onPrimaryContainer = Color(0xFF0B2A12),
    secondary = Color(0xFF7A5526),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFF3E0C0),
    onSecondaryContainer = Color(0xFF2C1C05),
    tertiary = Color(0xFF35626E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFCFE6EC),
    onTertiaryContainer = Color(0xFF0A2229),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF7F6EF),
    onBackground = Color(0xFF1B1D18),
    surface = Color(0xFFF7F6EF),
    onSurface = Color(0xFF1B1D18),
    surfaceVariant = Color(0xFFE2E4D8),
    onSurfaceVariant = Color(0xFF454A40),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFEFDF8),
    surfaceContainer = Color(0xFFF0F0E6),
    surfaceContainerHigh = Color(0xFFEAEADF),
    surfaceContainerHighest = Color(0xFFE3E4D8),
    outline = Color(0xFF717769),
    outlineVariant = Color(0xFFC6CABB),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF9CD49F),
    onPrimary = Color(0xFF06391A),
    primaryContainer = Color(0xFF1F5130),
    onPrimaryContainer = Color(0xFFCDE8C9),
    secondary = Color(0xFFE3C28E),
    onSecondary = Color(0xFF40290A),
    secondaryContainer = Color(0xFF5A4220),
    onSecondaryContainer = Color(0xFFF3E0C0),
    tertiary = Color(0xFFA3CDD8),
    onTertiary = Color(0xFF05363F),
    tertiaryContainer = Color(0xFF214E59),
    onTertiaryContainer = Color(0xFFCFE6EC),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    errorContainer = Color(0xFF8C1D18),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF11150F),
    onBackground = Color(0xFFE1E4DA),
    surface = Color(0xFF11150F),
    onSurface = Color(0xFFE1E4DA),
    surfaceVariant = Color(0xFF434840),
    onSurfaceVariant = Color(0xFFC3C9BA),
    surfaceContainerLowest = Color(0xFF0B0F0A),
    surfaceContainerLow = Color(0xFF1A1F18),
    surfaceContainer = Color(0xFF1E241C),
    surfaceContainerHigh = Color(0xFF282E26),
    surfaceContainerHighest = Color(0xFF333930),
    outline = Color(0xFF8D9386),
    outlineVariant = Color(0xFF434840),
)

private val AppTypography = Typography().run {
    copy(
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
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
        OccurrenceState.ACTIVE -> StateLook(colors.primary, colors.onPrimary, Icons.Rounded.Bolt)
        OccurrenceState.AWAITING_START -> StateLook(colors.primaryContainer, colors.onPrimaryContainer, Icons.Rounded.PlayArrow)
        OccurrenceState.OVERDUE -> StateLook(colors.secondary, colors.onSecondary, Icons.Rounded.Timelapse)
        OccurrenceState.EXPIRED -> StateLook(colors.surfaceContainerHighest, colors.onSurface, Icons.Rounded.HourglassDisabled)
        OccurrenceState.POSTPONED -> StateLook(colors.secondaryContainer, colors.onSecondaryContainer, Icons.Rounded.Snooze)
        OccurrenceState.COMPLETED -> StateLook(colors.tertiaryContainer, colors.onTertiaryContainer, Icons.Rounded.CheckCircle)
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
