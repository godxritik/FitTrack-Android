package com.fittrack.app.data.repository

import com.fittrack.app.data.storage.DocumentSpec
import com.fittrack.app.data.storage.StorageEnvironment
import com.fittrack.app.data.storage.StorageException
import com.fittrack.app.domain.model.settings.AppSettings
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow

/**
 * `settings.json`. A missing file means defaults (nothing is written until the user changes a
 * setting). A damaged or newer-version file is reported, never silently replaced.
 */
class JsonSettingsRepository(
    env: StorageEnvironment,
    notices: InMemoryStorageNotices,
) : SettingsRepository {

    private val store = env.store(env.paths.topLevel(FILE_NAME), DocumentSpec(AppSettings.serializer()))
    private val document = ObservedDocument(store, DocumentKind.SETTINGS, notices, validate = { null }, missingValue = AppSettings())

    override fun observe(): Flow<DocumentState<AppSettings>> = document.observe()

    override suspend fun update(change: (AppSettings) -> AppSettings): DataResult<AppSettings> = try {
        DataResult.Ok(store.update(initial = { AppSettings() }, transform = change).value)
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    override suspend fun resetUnreadable(): DataResult<AppSettings> = try {
        store.write(AppSettings())
        DataResult.Ok(AppSettings())
    } catch (e: StorageException) {
        DataResult.Err(e.toDataError())
    }

    override fun retry() = document.retry()

    companion object {
        const val FILE_NAME = "settings.json"
    }
}
