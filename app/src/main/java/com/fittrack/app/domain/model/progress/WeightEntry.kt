package com.fittrack.app.domain.model.progress

import com.fittrack.app.domain.serialization.InstantIsoSerializer
import com.fittrack.app.domain.serialization.LocalDateIsoSerializer
import java.time.Instant
import java.time.LocalDate
import kotlinx.serialization.Serializable

/**
 * One body-weight measurement (DATA_SCHEMA `weight_log.json`).
 *
 * - [date] is the local calendar date the measurement belongs to (it may be in the past).
 * - [weightKg] is canonical kilograms; the entered unit is a display preference only.
 * - [createdAt] / [updatedAt] are UTC instants of when the entry was recorded and last edited.
 *
 * Policy: at most one measurement per date. Adding a second one for the same date is a conflict;
 * the user edits the existing entry instead. Nothing is overwritten silently.
 */
@Serializable
data class WeightEntry(
    val id: String,
    @Serializable(with = LocalDateIsoSerializer::class) val date: LocalDate,
    val weightKg: Double,
    @Serializable(with = InstantIsoSerializer::class) val createdAt: Instant,
    @Serializable(with = InstantIsoSerializer::class) val updatedAt: Instant,
)

/** The persisted document. Order on disk is not significant; readers sort. */
@Serializable
data class WeightLog(val entries: List<WeightEntry> = emptyList()) {

    /** Newest first: by date, then by last update, then by id (deterministic). */
    fun newestFirst(): List<WeightEntry> =
        entries.sortedWith(
            compareByDescending<WeightEntry> { it.date }
                .thenByDescending { it.updatedAt }
                .thenBy { it.id },
        )

    /** The latest measurement, or null when the history is empty. */
    fun latest(): WeightEntry? = newestFirst().firstOrNull()

    /** The earliest measurement (by date), or null when the history is empty. */
    fun earliest(): WeightEntry? = newestFirst().lastOrNull()
}
