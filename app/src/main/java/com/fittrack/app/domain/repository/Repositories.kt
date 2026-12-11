package com.fittrack.app.domain.repository

import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.model.progress.WeightLog
import com.fittrack.app.domain.model.settings.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/** Storage problems in domain terms (no storage-layer types leak into ViewModels). */
enum class DataErrorKind {
    /** The file is damaged and could not be restored from its backup copy. A copy was quarantined. */
    CORRUPTED,

    /** Written by a newer app version. It is never overwritten. */
    UNSUPPORTED_VERSION,

    /** An older version could not be migrated. The original is untouched. */
    MIGRATION_FAILED,
    READ_FAILED,
    WRITE_FAILED,
    INSUFFICIENT_STORAGE,

    /** The operation conflicts with existing data (for example a second weight entry on one date). */
    CONFLICT,

    /** The referenced item does not exist. */
    NOT_FOUND,

    /** The data failed domain validation. Details are in [DataError.issues]. */
    INVALID,
}

data class DataError(val kind: DataErrorKind, val issues: List<DomainIssue> = emptyList())

sealed interface DataResult<out T> {
    data class Ok<out T>(val value: T) : DataResult<T>
    data class Err(val error: DataError) : DataResult<Nothing>
}

/** Observable state of a single persisted document. */
sealed interface DocumentState<out T> {
    data object Loading : DocumentState<Nothing>
    data object Missing : DocumentState<Nothing>
    data class Available<out T>(val value: T) : DocumentState<T>

    /** The file exists but could not be loaded. Nothing has been replaced. */
    data class Failed(val error: DataError) : DocumentState<Nothing>
}

/** Which document a storage notice refers to. */
enum class DocumentKind { PROFILE, WEIGHT_HISTORY, SETTINGS, FOOD_LIBRARY, FOOD_LOG, FAVOURITES, EXERCISE_LIBRARY, WORKOUT_LOG }

/** Reported when a damaged file was automatically restored from its backup copy. */
data class RecoveryNotice(val document: DocumentKind, val id: Long)

/** App-wide channel of recovery notices so the UI can tell the user what happened. */
interface StorageNotices {
    val notices: StateFlow<List<RecoveryNotice>>
    fun dismiss(id: Long)
}

interface ProfileRepository {
    /** Emits the current state, then every committed change. Load failures become [DocumentState.Failed]. */
    fun observe(): Flow<DocumentState<Profile>>

    suspend fun get(): DocumentState<Profile>

    /** Writes a new profile. Fails with CONFLICT if a readable profile already exists. */
    suspend fun create(profile: Profile): DataResult<Profile>

    /**
     * Applies [change] to the stored profile atomically. The id and createdAt are preserved and
     * updatedAt is set by the repository. The result is validated before writing.
     */
    suspend fun update(change: (Profile) -> Profile): DataResult<Profile>

    /**
     * Explicit, user-confirmed replacement of an unreadable profile file (the damaged copy is
     * kept in quarantine). Refused for UNSUPPORTED_VERSION files, which are never overwritten.
     */
    suspend fun replaceUnreadable(profile: Profile): DataResult<Profile>

    /** Re-reads from disk after a failure (for retry actions). */
    fun retry()
}

interface WeightRepository {
    fun observe(): Flow<DocumentState<WeightLog>>

    suspend fun get(): DocumentState<WeightLog>

    /** Adds a measurement. CONFLICT if one already exists for that date; INVALID for bad values or future dates. */
    suspend fun add(entry: WeightEntry): DataResult<WeightEntry>

    /** Replaces the entry with the same id. CONFLICT if the new date collides with another entry. */
    suspend fun edit(entry: WeightEntry): DataResult<WeightEntry>

    /** Removes an entry. CONFLICT when it is the only remaining measurement (edit it instead). */
    suspend fun delete(id: String): DataResult<Unit>

    /**
     * Creates the history with [initial] only if the history file does not exist yet. Used when a
     * profile is created and for repair after an interrupted creation. Never touches an existing file.
     */
    suspend fun initializeIfMissing(initial: WeightEntry): DataResult<Boolean>

    fun retry()
}

interface SettingsRepository {
    /** Missing settings resolve to defaults ([AppSettings]); they are not written until changed. */
    fun observe(): Flow<DocumentState<AppSettings>>

    suspend fun update(change: (AppSettings) -> AppSettings): DataResult<AppSettings>

    /**
     * Explicit, user-confirmed reset of an unreadable settings file to defaults (the damaged copy is
     * quarantined). Refused for UNSUPPORTED_VERSION files.
     */
    suspend fun resetUnreadable(): DataResult<AppSettings>

    fun retry()
}
