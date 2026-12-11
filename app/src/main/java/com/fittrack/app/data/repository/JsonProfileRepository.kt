package com.fittrack.app.data.repository

import com.fittrack.app.data.storage.DocumentSpec
import com.fittrack.app.data.storage.StorageEnvironment
import com.fittrack.app.data.storage.StorageException
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.repository.DataError
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.validation.ProfileValidator
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

/**
 * `profile.json` through the M1 store: atomic writes, per-file locking, backup recovery and schema
 * checks. Update rules: id, createdAt and the starting weight are preserved; updatedAt is set here.
 */
class JsonProfileRepository(
    env: StorageEnvironment,
    private val notices: InMemoryStorageNotices,
) : ProfileRepository {

    private val clock = env.clock
    private val store = env.store(env.paths.topLevel(FILE_NAME), DocumentSpec(Profile.serializer()))
    private val document = ObservedDocument(store, DocumentKind.PROFILE, notices, ::invalidReason)

    override fun observe(): Flow<DocumentState<Profile>> = document.observe()

    override suspend fun get(): DocumentState<Profile> = document.load()

    override suspend fun create(profile: Profile): DataResult<Profile> {
        invalidReason(profile)?.let { return DataResult.Err(it) }
        return try {
            val result = store.readOrInitialize { profile }
            if (result.initialized) DataResult.Ok(profile) else DataResult.Err(DataError(DataErrorKind.CONFLICT))
        } catch (e: StorageException) {
            DataResult.Err(e.toDataError())
        }
    }

    override suspend fun update(change: (Profile) -> Profile): DataResult<Profile> = try {
        val result = store.update { current ->
            val next = change(current).copy(
                id = current.id,
                createdAt = current.createdAt,
                weightKg = current.weightKg,
                updatedAt = clock.instant(),
            )
            invalidReason(next)?.let { throw AbortUpdate(it) }
            next
        }
        DataResult.Ok(result.value)
    } catch (e: AbortUpdate) {
        DataResult.Err(e.error)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    override suspend fun replaceUnreadable(profile: Profile): DataResult<Profile> {
        invalidReason(profile)?.let { return DataResult.Err(it) }
        return when (val current = get()) {
            is DocumentState.Available -> DataResult.Err(DataError(DataErrorKind.CONFLICT))
            DocumentState.Missing, DocumentState.Loading -> create(profile)
            is DocumentState.Failed -> {
                if (current.error.kind == DataErrorKind.UNSUPPORTED_VERSION) {
                    return DataResult.Err(current.error)
                }
                try {
                    store.write(profile)
                    DataResult.Ok(profile)
                } catch (e: StorageException) {
                    DataResult.Err(e.toDataError())
                }
            }
        }
    }

    override fun retry() = document.retry()

    private fun invalidReason(profile: Profile): DataError? =
        when (val result = ProfileValidator.validate(profile, LocalDate.now(clock))) {
            is CalcResult.Failure -> DataError(DataErrorKind.INVALID, result.issues)
            is CalcResult.Success -> null
        }

    companion object {
        const val FILE_NAME = "profile.json"
    }
}
