package com.fittrack.app.data.storage

import com.fittrack.app.core.DispatcherProvider
import java.io.File
import java.io.IOException
import java.time.Clock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Everything the stores share; built once by the DI container (or by tests with temp dirs). */
class StorageEnvironment(
    val paths: StoragePaths,
    val dispatchers: DispatcherProvider,
    val clock: Clock = Clock.systemUTC(),
    val locks: FileLocks = FileLocks(),
    val ops: FileOps = JvmFileOps(),
    val json: Json = FitTrackJson,
) {
    val writer: AtomicFileWriter = AtomicFileWriter(ops, paths)

    fun <T : Any> store(file: File, spec: DocumentSpec<T>): JsonFileStore<T> = JsonFileStore(file, spec, this)
}

/** Describes automatic repair performed while reading. */
data class RecoveryReport(
    /** Name (relative to the storage root) of the file that now holds the corrupted original. */
    val quarantinedAs: String,
    val problem: CorruptionKind,
    val detail: String?,
)

sealed interface ReadResult<out T> {
    /** The file does not exist (distinct from empty/corrupted, which are errors or recoveries). */
    data object Missing : ReadResult<Nothing>

    data class Loaded<out T>(
        val value: T,
        /** Non-null when the primary file was corrupted and restored from its backup. */
        val recovery: RecoveryReport? = null,
        /** Non-null when the stored document was older and has been migrated to the current schema. */
        val migratedFromVersion: Int? = null,
        /** True when [JsonFileStore.readOrInitialize] created the file from its default. */
        val initialized: Boolean = false,
    ) : ReadResult<T>
}

data class WriteResult(
    /** Quarantine file that now holds a corrupted file this write replaced, if any. */
    val replacedCorruptedAs: String?,
)

data class UpdateResult<out T>(val value: T, val recovery: RecoveryReport?)

/** Observable committed state of one document. */
sealed interface StoreState<out T> {
    data object Absent : StoreState<Nothing>
    data class Present<out T>(val value: T) : StoreState<T>
}

/**
 * Typed, crash-safe store for one JSON document on disk.
 *
 * Guarantees (details in ARCHITECTURE §5):
 * - Writes go through [AtomicFileWriter]: old or new content, never partial.
 * - All operations on the same canonical file are serialized by one [kotlinx.coroutines.sync.Mutex]
 *   shared by every store instance of that file ([FileLocks]); read-modify-write runs entirely
 *   under it, so concurrent [update]s do not lose changes.
 * - Once a disk operation starts it runs to completion even if the caller is cancelled
 *   ([NonCancellable]); a cancelled caller may therefore see its change committed, but state is
 *   never half-applied. Waiting for the lock is cancellable.
 * - Observable state and the in-memory cache change only after a successful commit. Reads are
 *   served from that cache without touching the disk.
 * - Corruption never silently replaces data: see [read] and [write].
 * - Disk work runs on `dispatchers.io`; callers can be on any thread.
 *
 * Limitations: in-process only (no cross-process locking); values must be immutable; code that
 * changes the file outside the store must call [FileLocks.invalidate]; [update]'s `transform`
 * must not call back into a store of the same file (non-reentrant lock).
 */
class JsonFileStore<T : Any> internal constructor(
    private val file: File,
    spec: DocumentSpec<T>,
    private val env: StorageEnvironment,
) {
    private val codec = DocumentCodec(spec, env.json)
    private val entry: FileLocks.Entry
    private val name: String

    init {
        env.paths.requireInside(file)
        entry = env.locks.entryFor(file)
        name = env.paths.relativeName(file)
    }

    /**
     * Reads the document.
     *
     * - file absent → [ReadResult.Missing]
     * - valid → [ReadResult.Loaded] (migrated to the current schema if older; the migrated form is
     *   persisted and the old content kept as `.bak`)
     * - corrupted primary + valid backup → backup restored, corrupted original copied to a unique
     *   quarantine file, reported in [ReadResult.Loaded.recovery]
     * - corrupted primary and no valid backup → throws [StorageException.Corrupted]; the primary is
     *   left untouched and a copy is quarantined
     * - newer/unsupported schema → throws [StorageException.UnsupportedSchemaVersion]; nothing is
     *   modified and the backup is NOT used
     */
    suspend fun read(): ReadResult<T> {
        cached()?.let { return it }
        return locked { loadLocked() }
    }

    /** Like [read], but creates the file from [default] when it is missing. */
    suspend fun readOrInitialize(default: () -> T): ReadResult.Loaded<T> {
        cached()?.let { if (it is ReadResult.Loaded) return it }
        return locked {
            when (val result = loadLocked()) {
                is ReadResult.Loaded -> result
                ReadResult.Missing -> {
                    val value = default()
                    commitLocked(value, BackupPolicy.NONE)
                    ReadResult.Loaded(value, initialized = true)
                }
            }
        }
    }

    /**
     * Replaces the document with [value]. The value is serialized before anything is touched.
     * If the existing file is corrupted it is first copied to quarantine (reported in the result)
     * and then replaced; if it declares an unsupported schema version the write is refused.
     */
    suspend fun write(value: T): WriteResult {
        val bytes = codec.encode(value)
        return locked {
            var replaced: String? = null
            val policy = when (val state = inspectLocked()) {
                Inspection.Missing -> BackupPolicy.NONE
                is Inspection.Valid -> BackupPolicy.PRESERVE_PREVIOUS
                is Inspection.Corrupt -> {
                    replaced = quarantineCorrupt(state.bytes)
                    BackupPolicy.NONE
                }
            }
            env.writer.write(file, bytes, policy)
            publish(value)
            WriteResult(replaced)
        }
    }

    /**
     * Atomic read-modify-write. [initial] supplies the starting value when the file is missing;
     * without it a missing file throws [StorageException.FileNotFound]. If [transform] throws,
     * nothing is written.
     */
    suspend fun update(initial: (() -> T)? = null, transform: (T) -> T): UpdateResult<T> = locked {
        val loaded = loadLocked()
        val (current, recovery, policy) = when (loaded) {
            is ReadResult.Loaded -> Triple(loaded.value, loaded.recovery, BackupPolicy.PRESERVE_PREVIOUS)
            ReadResult.Missing -> {
                val seed = initial ?: throw StorageException.FileNotFound(name)
                Triple(seed(), null, BackupPolicy.NONE)
            }
        }
        val next = transform(current)
        commitLocked(next, policy)
        UpdateResult(next, recovery)
    }

    /**
     * Deletes the document, its backup and temp files. Quarantine files are kept. This is an
     * explicit destructive action; callers are expected to have confirmed with the user.
     */
    suspend fun delete(): Boolean = locked {
        val existed = env.writer.delete(file)
        entry.published.value = FileLocks.Published.Absent
        existed
    }

    /**
     * Committed state as a flow: emits the current state first (loading it if necessary), then
     * every later committed change. Load errors surface as exceptions to the collector.
     */
    fun observe(): Flow<StoreState<T>> = flow {
        if (entry.published.value is FileLocks.Published.Unknown) read()
        emitAll(
            entry.published
                .filter { it !is FileLocks.Published.Unknown }
                .map { toState(it) },
        )
    }

    // ------------------------------------------------------------------------------------------
    // Everything below runs with the file lock held, on the I/O dispatcher, non-cancellable.
    // ------------------------------------------------------------------------------------------

    private suspend fun <R> locked(block: () -> R): R =
        entry.mutex.withLock {
            withContext(env.dispatchers.io + NonCancellable) { block() }
        }

    private sealed interface Inspection {
        data object Missing : Inspection
        class Valid(val value: Any) : Inspection
        class Corrupt(val bytes: ByteArray, val kind: CorruptionKind, val detail: String?) : Inspection
    }

    /** Current on-disk state without repairing anything. Uses the cache when it is known. */
    private fun inspectLocked(): Inspection {
        when (val known = entry.published.value) {
            FileLocks.Published.Absent -> return Inspection.Missing
            is FileLocks.Published.Present -> return Inspection.Valid(known.value as Any)
            FileLocks.Published.Unknown -> Unit
        }
        sweepOrphans()
        val bytes = readFile(file) ?: run {
            entry.published.value = FileLocks.Published.Absent
            return Inspection.Missing
        }
        return when (val outcome = codec.decode(bytes)) {
            is DecodeOutcome.Ok -> {
                publish(outcome.value)
                Inspection.Valid(outcome.value)
            }
            is DecodeOutcome.Corrupt -> Inspection.Corrupt(bytes, outcome.kind, outcome.detail)
            is DecodeOutcome.UnsupportedVersion -> throw unsupported(outcome.found)
            is DecodeOutcome.MigrationFailed -> throw migrationFailed(outcome)
        }
    }

    private fun loadLocked(): ReadResult<T> {
        cached()?.let { return it }
        sweepOrphans()
        val bytes = readFile(file) ?: run {
            entry.published.value = FileLocks.Published.Absent
            return ReadResult.Missing
        }
        return when (val outcome = codec.decode(bytes)) {
            is DecodeOutcome.Ok -> {
                if (outcome.migratedFromVersion != null) persistMigration(outcome.canonicalBytes)
                publish(outcome.value)
                ReadResult.Loaded(outcome.value, migratedFromVersion = outcome.migratedFromVersion)
            }
            is DecodeOutcome.Corrupt -> recover(bytes, outcome)
            is DecodeOutcome.UnsupportedVersion -> throw unsupported(outcome.found)
            is DecodeOutcome.MigrationFailed -> throw migrationFailed(outcome)
        }
    }

    /** Best effort: if persisting fails the migrated value is still returned and migration reruns next time. */
    private fun persistMigration(canonicalBytes: ByteArray) {
        try {
            env.writer.write(file, canonicalBytes, BackupPolicy.PRESERVE_PREVIOUS)
        } catch (_: StorageException.WriteFailed) {
            // keep the old file as is
        } catch (_: StorageException.InsufficientStorage) {
            // keep the old file as is
        }
    }

    private fun recover(corruptBytes: ByteArray, problem: DecodeOutcome.Corrupt): ReadResult<T> {
        val backupFile = env.paths.backupFileFor(file)
        val backupBytes = readFile(backupFile)
        var status = BackupStatus.MISSING
        var candidate: DecodeOutcome.Ok<T>? = null
        if (backupBytes != null) {
            when (val outcome = codec.decode(backupBytes)) {
                is DecodeOutcome.Ok -> {
                    status = BackupStatus.VALID
                    candidate = outcome
                }
                is DecodeOutcome.Corrupt -> status = BackupStatus.CORRUPTED
                is DecodeOutcome.UnsupportedVersion -> status = BackupStatus.UNSUPPORTED_SCHEMA
                is DecodeOutcome.MigrationFailed -> status = BackupStatus.CORRUPTED
            }
        }

        val quarantined = quarantineCorrupt(corruptBytes)
        if (candidate == null) {
            throw StorageException.Corrupted(name, problem.kind, problem.detail, status, quarantined)
        }
        try {
            // The corrupted original is already preserved; replace the primary with the validated backup.
            env.writer.write(file, candidate.canonicalBytes, BackupPolicy.NONE)
        } catch (e: StorageException) {
            throw StorageException.RecoveryFailed(name, "restore-from-backup", e.cause ?: e)
        }
        publish(candidate.value)
        return ReadResult.Loaded(
            candidate.value,
            recovery = RecoveryReport(quarantined, problem.kind, problem.detail),
            migratedFromVersion = candidate.migratedFromVersion,
        )
    }

    /** Copies the (corrupted) primary to a unique quarantine file, once per distinct content. */
    private fun quarantineCorrupt(corruptBytes: ByteArray): String {
        val hash = corruptBytes.contentHashCode()
        entry.quarantinedByHash[hash]?.let { existing ->
            if (env.ops.exists(File(file.parentFile, existing.substringAfterLast('/')))) return existing
        }
        val target = env.paths.quarantineFileFor(file, env.clock, env.ops::exists)
        try {
            env.ops.copySynced(file, target)
        } catch (e: IOException) {
            throw StorageException.RecoveryFailed(name, "quarantine", e)
        }
        val quarantinedName = env.paths.relativeName(target)
        entry.quarantinedByHash[hash] = quarantinedName
        return quarantinedName
    }

    private fun commitLocked(value: T, policy: BackupPolicy) {
        val bytes = codec.encode(value)
        env.writer.write(file, bytes, policy)
        publish(value)
    }

    private fun publish(value: Any?) {
        entry.published.value = FileLocks.Published.Present(value)
    }

    private fun sweepOrphans() {
        if (entry.orphansSwept) return
        try {
            env.ops.delete(env.paths.tempFileFor(file))
            env.ops.delete(env.paths.backupTempFileFor(file))
            entry.orphansSwept = true
        } catch (_: IOException) {
            // A read must not fail because a leftover could not be removed; retried on the next access
            // and unconditionally before the next write.
        }
    }

    private fun readFile(target: File): ByteArray? = try {
        env.ops.readBytes(target)
    } catch (e: IOException) {
        throw StorageException.ReadFailed(env.paths.relativeName(target), e)
    }

    private fun unsupported(found: Int) = StorageException.UnsupportedSchemaVersion(
        name, found, codec.currentVersion(), codec.oldestSupportedVersion(),
    )

    private fun migrationFailed(outcome: DecodeOutcome.MigrationFailed) =
        StorageException.MigrationFailed(name, outcome.from, outcome.to, outcome.reason)

    @Suppress("UNCHECKED_CAST")
    private fun cached(): ReadResult<T>? = when (val known = entry.published.value) {
        FileLocks.Published.Unknown -> null
        FileLocks.Published.Absent -> ReadResult.Missing
        is FileLocks.Published.Present -> ReadResult.Loaded(known.value as T)
    }

    @Suppress("UNCHECKED_CAST")
    private fun toState(published: FileLocks.Published): StoreState<T> = when (published) {
        FileLocks.Published.Absent, FileLocks.Published.Unknown -> StoreState.Absent
        is FileLocks.Published.Present -> StoreState.Present(published.value as T)
    }
}
