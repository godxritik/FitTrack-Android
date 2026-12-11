package com.fittrack.app.data.storage

import java.io.IOException

/**
 * Typed storage failures.
 *
 * Privacy rule: messages and fields contain only relative file names, version numbers,
 * enum values and exception class names. They never contain JSON content, parser excerpts
 * or values from the user's data. (kotlinx.serialization exception messages can embed input
 * excerpts, so their messages are deliberately never copied here.)
 */
sealed class StorageException(message: String, cause: Throwable? = null) : Exception(message, cause) {

    /** A read-style operation needed the file but it does not exist. */
    class FileNotFound(val file: String) : StorageException("File not found: $file")

    /** A path failed validation (traversal, absolute path, bad name, escapes the storage root). */
    class InvalidPath(val reason: String) : StorageException("Invalid storage path: $reason")

    /** The value could not be encoded. Nothing was written. */
    class SerializationFailure(val type: String, val causeType: String) :
        StorageException("Could not serialize $type ($causeType)")

    /**
     * The primary file is corrupted and no valid backup could restore it. The primary file is
     * left in place (never deleted) and a copy was kept at [quarantinedAs] when possible.
     * Recoverable by an explicit decision: `JsonFileStore.write` replaces the corrupted file.
     */
    class Corrupted(
        val file: String,
        val kind: CorruptionKind,
        val detail: String?,
        val backup: BackupStatus,
        val quarantinedAs: String?,
    ) : StorageException(
        "Corrupted file $file ($kind${detail?.let { ": $it" } ?: ""}); backup=$backup; quarantinedAs=$quarantinedAs",
    )

    /** The file declares a schema version this build cannot read (newer, or older than supported). */
    class UnsupportedSchemaVersion(
        val file: String,
        val found: Int,
        val current: Int,
        val oldestSupported: Int,
    ) : StorageException(
        "Unsupported schema version $found in $file (supported $oldestSupported..$current)",
    )

    /** A migration step failed or produced content that does not decode. Source file is untouched. */
    class MigrationFailed(
        val file: String?,
        val fromVersion: Int,
        val toVersion: Int,
        val reason: String,
    ) : StorageException("Migration $fromVersion -> $toVersion failed${file?.let { " for $it" } ?: ""}: $reason")

    class ReadFailed(val file: String, cause: IOException) :
        StorageException("Could not read $file", cause)

    class WriteFailed(val file: String, val stage: WriteStage, cause: IOException) :
        StorageException("Could not write $file (stage $stage)", cause)

    /** The disk is full. Detected from the OS error text, which is best-effort. */
    class InsufficientStorage(val file: String, val stage: WriteStage, cause: IOException) :
        StorageException("Insufficient storage while writing $file (stage $stage)", cause)

    /** I/O failed while recovering from corruption. Original files were not discarded. */
    class RecoveryFailed(val file: String, val stage: String, cause: Throwable?) :
        StorageException("Recovery of $file failed at $stage", cause)
}

enum class WriteStage { PREPARE, TEMP_WRITE, BACKUP, REPLACE, DELETE }

enum class CorruptionKind {
    EMPTY,
    INVALID_ENCODING,
    MALFORMED_JSON,
    NOT_AN_OBJECT,
    MISSING_SCHEMA_VERSION,
    INVALID_SCHEMA_VERSION,

    /** Valid JSON with a supported version whose content does not match the expected model. */
    SCHEMA_MISMATCH,
}

/** State of the backup (`.bak`) file when recovery was attempted. */
enum class BackupStatus { MISSING, CORRUPTED, UNSUPPORTED_SCHEMA, VALID }

/** Best-effort disk-full detection; Java exposes no portable ENOSPC code. */
internal fun IOException.looksLikeDiskFull(): Boolean {
    val text = message.orEmpty().lowercase()
    return "no space left" in text || "not enough space" in text || "disk full" in text
}
