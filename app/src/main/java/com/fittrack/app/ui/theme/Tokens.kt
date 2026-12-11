package com.fittrack.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Spacing scale (4 dp grid). */
@Immutable
data class FitTrackSpacing(
    val xxs: Dp = 2.dp,
    val xs: Dp = 4.dp,
    val s: Dp = 8.dp,
    val m: Dp = 12.dp,
    val l: Dp = 16.dp,
    val xl: Dp = 24.dp,
    val xxl: Dp = 32.dp,
    /** Horizontal screen margin. */
    val screen: Dp = 16.dp,
    /** Minimum touch target (Material accessibility guidance). */
    val touchTarget: Dp = 48.dp,
    /** Height of list rows and choice rows. */
    val row: Dp = 56.dp,
)

/** Elevation is used sparingly: surfaces are separated by tone and hairlines, not shadows. */
@Immutable
data class FitTrackElevation(
    val flat: Dp = 0.dp,
    val raised: Dp = 1.dp,
    val overlay: Dp = 3.dp,
)

/** Animation durations in milliseconds. */
@Immutable
data class FitTrackMotion(
    val short: Int = 150,
    val medium: Int = 250,
)

/** Modest corner radii; FitTrack avoids heavily rounded containers. */
internal val FitTrackShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(6.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp),
)

internal val LocalSpacing = staticCompositionLocalOf { FitTrackSpacing() }
internal val LocalElevation = staticCompositionLocalOf { FitTrackElevation() }
internal val LocalMotion = staticCompositionLocalOf { FitTrackMotion() }
internal val LocalFitTrackColors = staticCompositionLocalOf { DarkFitTrackColors }
