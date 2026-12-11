package com.fittrack.app.data.repository

import com.fittrack.app.data.storage.StorageException
import com.fittrack.app.domain.common.DomainIssue
import com.fittrack.app.domain.repository.DataError
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.RecoveryNotice
import com.fittrack.app.domain.repository.StorageNotices
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** Maps storage-layer failures to domain errors. Messages and content are not carried over. */
internal fun StorageException.toDataError(): DataError = DataError(
    when (this) {
        is StorageException.Corrupted -> DataErrorKind.CORRUPTED
        is StorageException.UnsupportedSchemaVersion -> DataErrorKind.UNSUPPORTED_VERSION
        is StorageException.MigrationFailed -> DataErrorKind.MIGRATION_FAILED
        is StorageException.ReadFailed -> DataErrorKind.READ_FAILED
        is StorageException.WriteFailed -> DataErrorKind.WRITE_FAILED
        is StorageException.InsufficientStorage -> DataErrorKind.INSUFFICIENT_STORAGE
        is StorageException.FileNotFound -> DataErrorKind.NOT_FOUND
        is StorageException.RecoveryFailed -> DataErrorKind.READ_FAILED
        is StorageException.SerializationFailure -> DataErrorKind.WRITE_FAILED
        is StorageException.InvalidPath -> DataErrorKind.WRITE_FAILED
    },
)

/**
 * Thrown inside a store `update` transform to abort without writing. It is not a
 * CancellationException, so cancellation is never confused with a domain refusal.
 */
internal class AbortUpdate(val error: DataError) : Exception() {
    constructor(kind: DataErrorKind, issues: List<DomainIssue> = emptyList()) : this(DataError(kind, issues))
}

class InMemoryStorageNotices : StorageNotices {
    private val state = MutableStateFlow<List<RecoveryNotice>>(emptyList())
    private var nextId = 0L

    override val notices: StateFlow<List<RecoveryNotice>> = state

    fun post(document: DocumentKind) {
        val id = synchronized(this) { ++nextId }
        state.update { it + RecoveryNotice(document, id) }
    }

    override fun dismiss(id: Long) {
        state.update { list -> list.filterNot { it.id == id } }
    }
}
