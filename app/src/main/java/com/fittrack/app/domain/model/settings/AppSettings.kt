package com.fittrack.app.domain.model.settings

import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.units.HeightUnit
import kotlinx.serialization.Serializable

enum class ThemePreference { SYSTEM, LIGHT, DARK }

/**
 * App-wide preferences (DATA_SCHEMA `settings.json`). Display units affect presentation only;
 * stored measurements are always canonical (kg, cm).
 *
 * Calculation preferences (exercise add-back, gross/net workout calories) are part of the
 * [com.fittrack.app.domain.model.profile.Profile] because they belong to the user's targets; the
 * Settings screen edits them there, so there is one source of truth for each value.
 */
@Serializable
data class AppSettings(
    val theme: ThemePreference = ThemePreference.SYSTEM,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val heightUnit: HeightUnit = HeightUnit.CM,
)
