package com.fittrack.app.data.repository

import com.fittrack.app.data.storage.JsonFileStore
import com.fittrack.app.data.storage.ReadResult
import com.fittrack.app.data.storage.StorageException
import com.fittrack.app.data.storage.StoreState
import com.fittrack.app.domain.repository.DataError
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.DocumentState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * Shared load/observe logic for one document:
 * - the first load goes through `read()` so automatic recovery is reported as a notice;
 * - later states come from the store's committed-state flow (only committed writes are seen);
 * - load errors become [DocumentState.Failed] and the flow waits for [retry];
 * - [validate] turns readable-but-invalid content into a failure without modifying the file.
 */
internal class ObservedDocument<T : Any>(
    private val store: JsonFileStore<T>,
    private val kind: DocumentKind,
    private val notices: InMemoryStorageNotices,
    private val validate: (T) -> DataError?,
    /** Value to report when the file does not exist; null reports [DocumentState.Missing]. */
    private val missingValue: T? = null,
) {
    private val retries = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observe(): Flow<DocumentState<T>> = retries.flatMapLatest {
        flow {
            emit(DocumentState.Loading)
            val first = load()
            emit(first)
            if (first !is DocumentState.Failed) {
                emitAll(store.observe().map { toState(it) })
            }
        }.catch { e ->
            if (e is StorageException) emit(DocumentState.Failed(e.toDataError())) else throw e
        }.distinctUntilChanged()
    }

    suspend fun load(): DocumentState<T> = try {
        when (val result = store.read()) {
            ReadResult.Missing -> missing()
            is ReadResult.Loaded -> {
                if (result.recovery != null) notices.post(kind)
                stateOf(result.value)
            }
        }
    } catch (e: StorageException) {
        DocumentState.Failed(e.toDataError())
    }

    fun retry() {
        retries.update { it + 1 }
    }

    private fun toState(state: StoreState<T>): DocumentState<T> = when (state) {
        StoreState.Absent -> missing()
        is StoreState.Present -> stateOf(state.value)
    }

    private fun stateOf(value: T): DocumentState<T> =
        validate(value)?.let { DocumentState.Failed(it) } ?: DocumentState.Available(value)

    private fun missing(): DocumentState<T> =
        missingValue?.let { DocumentState.Available(it) } ?: DocumentState.Missing
}
