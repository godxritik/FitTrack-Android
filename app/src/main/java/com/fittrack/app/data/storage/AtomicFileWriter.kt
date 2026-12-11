package com.fittrack.app.data.storage

import java.io.File
import java.io.IOException

/** Whether the previous primary file is kept as `<name>.bak` before being replaced. */
enum class BackupPolicy {
    NONE,

    /** Caller guarantees the current primary file is VALID; it becomes the recoverable backup. */
    PRESERVE_PREVIOUS,
}

/**
 * Replaces a file so readers see either the complete old content or the complete new content.
 *
 * Sequence (all in the target's directory, i.e. one filesystem):
 * 1. delete orphaned `<name>.tmp` / `<name>.bak.tmp` left by a crashed earlier attempt
 * 2. write new bytes to `<name>.tmp`, then force them to the device (`FileChannel.force`)
 * 3. if [BackupPolicy.PRESERVE_PREVIOUS]: copy primary to `<name>.bak.tmp`, force, atomically
 *    rename to `<name>.bak`
 * 4. atomically rename `<name>.tmp` over `<name>` (`Files.move(ATOMIC_MOVE)`; POSIX `rename(2)`)
 * 5. best-effort directory sync
 *
 * The primary file is never opened for writing or truncated; failure at any step before 4
 * leaves it byte-for-byte unchanged. There is no non-atomic fallback.
 *
 * Guarantees and limits:
 * - Atomic visibility: yes, provided the rename is atomic (it is on Android's ext4/f2fs).
 *   Concurrent readers in any process never see partial content.
 * - Durability against power loss: data is forced to disk before the rename, so a crash cannot
 *   leave a half-written new primary; but the rename itself is only durable after the
 *   directory entry reaches disk. Step 5 is best-effort (not possible on every platform), so
 *   after a power loss the previous complete version may reappear. Both outcomes are valid files.
 * - Serialization must already be done: callers pass finished bytes, so a serialization error
 *   can never touch the destination.
 * - Not safe for concurrent writers by itself; callers hold the per-file lock ([FileLocks]).
 */
class AtomicFileWriter(
    private val ops: FileOps,
    private val paths: StoragePaths,
) {

    /** Blocking. Throws [StorageException.WriteFailed] / [StorageException.InsufficientStorage]. */
    fun write(target: File, bytes: ByteArray, backup: BackupPolicy) {
        paths.requireInside(target)
        val name = paths.relativeName(target)
        val temp = paths.tempFileFor(target)
        val backupTemp = paths.backupTempFileFor(target)
        val backupFile = paths.backupFileFor(target)
        val parent = target.parentFile ?: throw StorageException.InvalidPath("file has no parent")

        try {
            ops.createDirectories(parent)
            // Orphans from a crash are never promoted: they may be partial. Deterministic cleanup.
            ops.delete(temp)
            ops.delete(backupTemp)
        } catch (e: IOException) {
            throw wrap(name, WriteStage.PREPARE, e)
        }

        try {
            ops.writeSynced(temp, bytes)
        } catch (e: IOException) {
            cleanup(temp, backupTemp)
            throw wrap(name, WriteStage.TEMP_WRITE, e)
        }

        if (backup == BackupPolicy.PRESERVE_PREVIOUS) {
            try {
                if (ops.exists(target)) {
                    ops.copySynced(target, backupTemp)
                    ops.moveAtomic(backupTemp, backupFile)
                }
            } catch (e: IOException) {
                cleanup(temp, backupTemp)
                throw wrap(name, WriteStage.BACKUP, e)
            }
        }

        try {
            ops.moveAtomic(temp, target)
        } catch (e: IOException) {
            cleanup(temp, backupTemp)
            throw wrap(name, WriteStage.REPLACE, e)
        }

        // Best effort; see class doc. A false result is not an error.
        ops.syncDirectory(parent)
    }

    /** Removes the primary and its auxiliary temp/backup files. Quarantine files are kept. */
    fun delete(target: File): Boolean {
        paths.requireInside(target)
        val name = paths.relativeName(target)
        try {
            ops.delete(paths.tempFileFor(target))
            ops.delete(paths.backupTempFileFor(target))
            ops.delete(paths.backupFileFor(target))
            val existed = ops.delete(target)
            target.parentFile?.let { ops.syncDirectory(it) }
            return existed
        } catch (e: IOException) {
            throw wrap(name, WriteStage.DELETE, e)
        }
    }

    private fun cleanup(vararg files: File) {
        for (file in files) {
            try {
                ops.delete(file)
            } catch (_: IOException) {
                // Leftovers are deleted deterministically by the next write; the original error is more useful.
            }
        }
    }

    private fun wrap(name: String, stage: WriteStage, e: IOException): StorageException =
        if (e.looksLikeDiskFull()) {
            StorageException.InsufficientStorage(name, stage, e)
        } else {
            StorageException.WriteFailed(name, stage, e)
        }
}
