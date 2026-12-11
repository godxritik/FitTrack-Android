package com.fittrack.app.domain.usecase

import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.WeightRepository
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

/** Source of new ids; injected so tests are deterministic. */
fun interface IdGenerator {
    fun newId(): String

    companion object {
        val Random: IdGenerator = IdGenerator { UUID.randomUUID().toString() }
    }
}

data class CreateProfileOutcome(
    val profile: Profile,
    /**
     * True when a first measurement was written. False when the write failed (repaired at next
     * start by [RepairInitialWeight]) or when a weight history already existed and was kept.
     */
    val initialWeightRecorded: Boolean,
)

/**
 * Creates the profile and its first weight measurement.
 *
 * The two documents live in separate files and there is no cross-file transaction. Order and
 * recovery (ARCHITECTURE §5.9):
 * 1. `profile.json` is written first. Its existence is what marks setup as complete.
 * 2. `weight_log.json` is created with one entry (today, the profile's starting weight) only if
 *    the file does not exist. An existing history is never modified here.
 * If step 2 fails or the app dies between the steps, the profile is valid on its own: the
 * effective weight falls back to the profile's starting weight, and [RepairInitialWeight] creates
 * the missing history on the next start.
 */
class CreateProfile(
    private val profiles: ProfileRepository,
    private val weights: WeightRepository,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    suspend operator fun invoke(profile: Profile): DataResult<CreateProfileOutcome> =
        finish(profiles.create(profile))

    /**
     * Same as [invoke], but replaces an unreadable `profile.json` (the damaged copy stays in
     * quarantine). Only called after the user explicitly chose to start a new profile. An existing
     * weight history is kept unchanged.
     */
    suspend fun replacingUnreadable(profile: Profile): DataResult<CreateProfileOutcome> =
        finish(profiles.replaceUnreadable(profile))

    private suspend fun finish(result: DataResult<Profile>): DataResult<CreateProfileOutcome> {
        val saved = when (result) {
            is DataResult.Err -> return result
            is DataResult.Ok -> result.value
        }
        val initial = weights.initializeIfMissing(initialEntry(saved, LocalDate.now(clock)))
        // Ok(false) means a history already existed and was left as it is; nothing new was recorded.
        return DataResult.Ok(CreateProfileOutcome(saved, initialWeightRecorded = (initial as? DataResult.Ok)?.value == true))
    }

    private fun initialEntry(profile: Profile, date: LocalDate) = WeightEntry(
        id = ids.newId(),
        date = date,
        weightKg = profile.weightKg,
        createdAt = clock.instant(),
        updatedAt = clock.instant(),
    )
}

/**
 * Startup repair for an interrupted profile creation: when a profile exists but the weight
 * history file was never created, record the profile's starting weight on the profile's creation
 * date. A history that exists (even an unreadable one) is never touched.
 */
class RepairInitialWeight(
    private val profiles: ProfileRepository,
    private val weights: WeightRepository,
    private val clock: Clock,
    private val ids: IdGenerator,
) {
    /** Returns true when a missing history was created. */
    suspend operator fun invoke(): Boolean {
        val profile = (profiles.get() as? DocumentState.Available)?.value ?: return false
        if (weights.get() !is DocumentState.Missing) return false
        val date = profile.createdAt.atZone(clock.zone).toLocalDate()
        val entry = WeightEntry(ids.newId(), date, profile.weightKg, clock.instant(), clock.instant())
        return (weights.initializeIfMissing(entry) as? DataResult.Ok)?.value == true
    }
}
