package com.fittrack.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import com.fittrack.app.domain.model.settings.ThemePreference

/**
 * FitTrack theme ("Dark Athletic"). Brand colours are always used: dynamic colour is deliberately
 * not applied, so the identity is consistent across devices (DECISIONS D-17 update).
 */
@Composable
fun FitTrackTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalSpacing provides FitTrackSpacing(),
        LocalElevation provides FitTrackElevation(),
        LocalMotion provides FitTrackMotion(),
        LocalFitTrackColors provides if (darkTheme) DarkFitTrackColors else LightFitTrackColors,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = FitTrackTypography,
            shapes = FitTrackShapes,
            content = content,
        )
    }
}

/** Resolves the stored preference against the system setting. */
@Composable
fun ThemePreference.isDark(): Boolean = when (this) {
    ThemePreference.SYSTEM -> isSystemInDarkTheme()
    ThemePreference.LIGHT -> false
    ThemePreference.DARK -> true
}

/** Accessors for FitTrack tokens that are not part of MaterialTheme. */
object FitTrack {
    val spacing: FitTrackSpacing
        @Composable @ReadOnlyComposable get() = LocalSpacing.current

    val elevation: FitTrackElevation
        @Composable @ReadOnlyComposable get() = LocalElevation.current

    val motion: FitTrackMotion
        @Composable @ReadOnlyComposable get() = LocalMotion.current

    val colors: FitTrackColors
        @Composable @ReadOnlyComposable get() = LocalFitTrackColors.current
}
