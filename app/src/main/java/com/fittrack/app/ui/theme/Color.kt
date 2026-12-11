package com.fittrack.app.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Raw palette. Screens never use these directly; they use MaterialTheme.colorScheme roles or
 * [FitTrackColors] semantic tokens.
 */
internal object Palette {
    // Dark Athletic neutrals (charcoal to near black)
    val Ink950 = Color(0xFF0B0C0E)
    val Ink900 = Color(0xFF0F1113)
    val Ink850 = Color(0xFF14171A)
    val Ink800 = Color(0xFF191C20)
    val Ink750 = Color(0xFF1E2226)
    val Ink700 = Color(0xFF24292E)
    val Ink600 = Color(0xFF2E343A)
    val Ink500 = Color(0xFF3C434A)
    val Ink300 = Color(0xFFA3AAA6)
    val Ink100 = Color(0xFFE6E9E5)

    // Restrained lime accent
    val Lime300 = Color(0xFFC8F15A)
    val Lime900 = Color(0xFF283510)
    val Lime100 = Color(0xFFE2F8A8)
    val Olive600 = Color(0xFF486100)
    val Olive900 = Color(0xFF121A00)

    // Light neutrals
    val Paper50 = Color(0xFFF6F7F4)
    val Paper0 = Color(0xFFFFFFFF)
    val Paper100 = Color(0xFFEFF1EC)
    val Paper150 = Color(0xFFE9ECE6)
    val Paper200 = Color(0xFFE3E6DF)
    val Paper300 = Color(0xFFDCE0D8)
    val Stone400 = Color(0xFFC3C9BE)
    val Stone600 = Color(0xFF737A70)
    val Stone700 = Color(0xFF474D45)
    val Stone900 = Color(0xFF191C18)

    // Macro hues (always paired with text labels, never colour-only)
    val CarbCyanDark = Color(0xFF6CC9DA)
    val CarbCyanLight = Color(0xFF006A7B)
    val FatAmberDark = Color(0xFFF1B45C)
    val FatAmberLight = Color(0xFF8B5200)

    val WarningDark = Color(0xFFF3C969)
    val WarningLight = Color(0xFF7A5900)
}

internal val DarkColors: ColorScheme = darkColorScheme(
    primary = Palette.Lime300,
    onPrimary = Palette.Olive900,
    primaryContainer = Palette.Lime900,
    onPrimaryContainer = Palette.Lime100,
    secondary = Color(0xFFB9C7B2),
    onSecondary = Color(0xFF1C241A),
    secondaryContainer = Color(0xFF2A3327),
    onSecondaryContainer = Color(0xFFD5E3CD),
    tertiary = Palette.CarbCyanDark,
    onTertiary = Color(0xFF00363F),
    tertiaryContainer = Color(0xFF004E5A),
    onTertiaryContainer = Color(0xFFA9EEFB),
    background = Palette.Ink900,
    onBackground = Palette.Ink100,
    surface = Palette.Ink900,
    onSurface = Palette.Ink100,
    surfaceVariant = Palette.Ink750,
    onSurfaceVariant = Palette.Ink300,
    surfaceContainerLowest = Palette.Ink950,
    surfaceContainerLow = Palette.Ink850,
    surfaceContainer = Palette.Ink800,
    surfaceContainerHigh = Palette.Ink750,
    surfaceContainerHighest = Palette.Ink700,
    outline = Palette.Ink500,
    outlineVariant = Palette.Ink600,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = Palette.Ink100,
    inverseOnSurface = Palette.Ink850,
    inversePrimary = Palette.Olive600,
    scrim = Color.Black,
)

internal val LightColors: ColorScheme = lightColorScheme(
    primary = Palette.Olive600,
    onPrimary = Palette.Paper0,
    primaryContainer = Palette.Lime300,
    onPrimaryContainer = Palette.Olive900,
    secondary = Color(0xFF56624F),
    onSecondary = Palette.Paper0,
    secondaryContainer = Color(0xFFD9E7D0),
    onSecondaryContainer = Color(0xFF141E10),
    tertiary = Palette.CarbCyanLight,
    onTertiary = Palette.Paper0,
    tertiaryContainer = Color(0xFFA9EEFB),
    onTertiaryContainer = Color(0xFF001F25),
    background = Palette.Paper50,
    onBackground = Palette.Stone900,
    surface = Palette.Paper50,
    onSurface = Palette.Stone900,
    surfaceVariant = Palette.Paper200,
    onSurfaceVariant = Palette.Stone700,
    surfaceContainerLowest = Palette.Paper0,
    surfaceContainerLow = Palette.Paper100,
    surfaceContainer = Palette.Paper150,
    surfaceContainerHigh = Palette.Paper200,
    surfaceContainerHighest = Palette.Paper300,
    outline = Palette.Stone600,
    outlineVariant = Palette.Stone400,
    error = Color(0xFFB3261E),
    onError = Palette.Paper0,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B),
    inverseSurface = Color(0xFF2E312C),
    inverseOnSurface = Palette.Paper100,
    inversePrimary = Palette.Lime300,
    scrim = Color.Black,
)

/** FitTrack semantic tokens that Material roles do not cover. */
@Immutable
data class FitTrackColors(
    val protein: Color,
    val carbohydrate: Color,
    val fat: Color,
    val warning: Color,
    /** Hairline used to separate surfaces without shadows. */
    val divider: Color,
    /** Background for grouped panels (metrics, list groups). */
    val panel: Color,
)

internal val DarkFitTrackColors = FitTrackColors(
    protein = Palette.Lime300,
    carbohydrate = Palette.CarbCyanDark,
    fat = Palette.FatAmberDark,
    warning = Palette.WarningDark,
    divider = Palette.Ink600,
    panel = Palette.Ink850,
)

internal val LightFitTrackColors = FitTrackColors(
    protein = Palette.Olive600,
    carbohydrate = Palette.CarbCyanLight,
    fat = Palette.FatAmberLight,
    warning = Palette.WarningLight,
    divider = Palette.Stone400,
    panel = Palette.Paper0,
)
