package com.fittrack.app.data.storage

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Day-sharded log directories (see DATA_SCHEMA.md §1). */
enum class DayShardKind(val directoryName: String) {
    FOOD_LOG("food_log"),
    WORKOUT_LOG("workout_log"),
}

/**
 * Central path resolution for everything FitTrack persists.
 *
 * [root] is the storage root, normally `context.filesDir/fittrack` (see `AppContainer`); this
 * class has no Android dependency so JVM tests can pass a temporary directory.
 *
 * Every public resolver validates its input and guarantees the result lies inside [root]
 * (canonical-path check, so symlinks cannot escape). Callers never build paths by hand.
 *
 * Layout (relative to [root]): `meta.json`, `profile.json`, …, `food_log/<date>.json`,
 * `workout_log/<date>.json`. Auxiliary files live next to their primary file:
 * `<name>.tmp`, `<name>.bak`, `<name>.bak.tmp`, `<name>.corrupt-<utc timestamp>[-n]`.
 * Staging/swap locations are siblings of [root] (same filesystem, required for atomic renames).
 */
class StoragePaths(root: File) {

    val root: File = root.absoluteFile

    private val canonicalRoot: String = canonical(this.root)

    /** Directory holding [root]; staging and swap locations live here (M11). */
    val parentDir: File get() = root.parentFile ?: throw StorageException.InvalidPath("storage root has no parent")

    /** Creates the root and the fixed day-shard directories. Idempotent. */
    fun ensureDirectories() {
        mkdirs(root)
        DayShardKind.entries.forEach { mkdirs(File(root, it.directoryName)) }
    }

    /** A top-level document such as `profile.json`. Name must match `[a-z][a-z0-9_]*\.json`. */
    fun topLevel(fileName: String): File {
        if (!TOP_LEVEL_NAME.matches(fileName)) throw StorageException.InvalidPath("bad top-level file name")
        return inside(File(root, fileName))
    }

    /** `food_log/2026-12-11.json` or `workout_log/2026-12-11.json`. */
    fun dayShard(kind: DayShardKind, date: LocalDate): File {
        val text = date.format(DateTimeFormatter.ISO_LOCAL_DATE)
        if (!DAY_NAME.matches(text)) throw StorageException.InvalidPath("date outside supported range")
        return inside(File(File(root, kind.directoryName), "$text.json"))
    }

    /**
     * Resolves an arbitrary relative path under [root] (for allow-listed names from archives
     * later). Rejects absolute paths, drive letters, backslashes, NUL, empty/`.`/`..`/hidden
     * segments and anything whose canonical location is outside [root].
     */
    fun resolve(relativePath: String): File {
        if (relativePath.isEmpty()) throw StorageException.InvalidPath("empty path")
        if (relativePath.startsWith("/")) throw StorageException.InvalidPath("absolute path")
        if ('\\' in relativePath) throw StorageException.InvalidPath("backslash in path")
        if ('\u0000' in relativePath) throw StorageException.InvalidPath("NUL in path")
        if (':' in relativePath) throw StorageException.InvalidPath("drive or stream separator in path")
        val segments = relativePath.split('/')
        for (segment in segments) {
            if (!SEGMENT.matches(segment)) throw StorageException.InvalidPath("invalid path segment")
        }
        return inside(File(root, segments.joinToString(File.separator)))
    }

    // ---- auxiliary files (same directory as the primary file, therefore same filesystem) ----

    fun tempFileFor(primary: File): File = sibling(primary, ".tmp")

    fun backupFileFor(primary: File): File = sibling(primary, ".bak")

    fun backupTempFileFor(primary: File): File = sibling(primary, ".bak.tmp")

    /**
     * Next free quarantine name for [primary], e.g. `profile.json.corrupt-20261211T120000123Z`
     * (`-1`, `-2`… appended on collision). Existence is checked with [exists]; callers hold the
     * per-file lock so the name cannot be taken between check and use.
     */
    fun quarantineFileFor(primary: File, clock: Clock, exists: (File) -> Boolean): File {
        val stamp = QUARANTINE_TIME.format(clock.instant().atOffset(ZoneOffset.UTC))
        val base = "${requireInside(primary).name}.corrupt-$stamp"
        var candidate = File(primary.parentFile, base)
        var counter = 0
        while (exists(candidate)) {
            counter += 1
            if (counter > MAX_QUARANTINE_SUFFIX) {
                throw StorageException.InvalidPath("no free quarantine name")
            }
            candidate = File(primary.parentFile, "$base-$counter")
        }
        return candidate
    }

    // ---- reserved for M10/M11 (no logic yet): staging, swap, journal ----

    /** `staging-<id>` next to [root]; id must be `[A-Za-z0-9-]{1,64}`. */
    fun stagingDir(id: String): File = File(parentDir, "staging-${checkId(id)}")

    /** `fittrack.old-<id>` next to [root]. */
    fun replacedDir(id: String): File = File(parentDir, "fittrack.old-${checkId(id)}")

    /** Journal marker for crash recovery of the directory swap; outside [root] because root is renamed. */
    fun swapJournal(): File = File(parentDir, "fittrack-swap.journal")

    /** Throws unless [file] is inside [root]; returns [file] for chaining. */
    fun requireInside(file: File): File = inside(file)

    fun isInside(file: File): Boolean = try {
        requireInside(file)
        true
    } catch (_: StorageException.InvalidPath) {
        false
    }

    /** Path relative to [root] with `/` separators, for error messages (never absolute device paths). */
    fun relativeName(file: File): String = try {
        File(canonical(file)).relativeTo(File(canonicalRoot)).path.replace(File.separatorChar, '/')
    } catch (_: IOException) {
        file.name
    } catch (_: IllegalArgumentException) {
        file.name
    }

    // ---- internals ----

    private fun sibling(primary: File, suffix: String): File {
        requireInside(primary)
        return File(primary.parentFile, primary.name + suffix)
    }

    private fun inside(file: File): File {
        val path = try {
            canonical(file)
        } catch (e: IOException) {
            throw StorageException.InvalidPath("path cannot be resolved")
        }
        if (path != canonicalRoot && !path.startsWith(canonicalRoot + File.separator)) {
            throw StorageException.InvalidPath("path escapes storage root")
        }
        return file
    }

    private fun mkdirs(dir: File) {
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            throw StorageException.WriteFailed(
                dir.name,
                WriteStage.PREPARE,
                IOException("Could not create directory"),
            )
        }
    }

    private fun checkId(id: String): String {
        if (!ID.matches(id)) throw StorageException.InvalidPath("invalid id")
        return id
    }

    /**
     * Real location with symbolic links and Windows junctions resolved. `File.canonicalPath` does
     * not resolve junctions, so a junction inside the root pointing outside it would pass that
     * check. Only the nearest existing ancestor is resolved with `toRealPath`; the rest of the
     * path (not yet created) is appended unchanged.
     */
    private fun canonical(file: File): String {
        var current: Path = file.absoluteFile.toPath().normalize()
        val missing = ArrayDeque<Path>()
        while (!Files.exists(current)) {
            missing.addFirst(current.fileName ?: return current.toString())
            current = current.parent ?: break
        }
        var real: Path = current.toRealPath()
        for (name in missing) real = real.resolve(name)
        return real.toString()
    }

    private companion object {
        val TOP_LEVEL_NAME = Regex("^[a-z][a-z0-9_]{0,63}\\.json$")
        val DAY_NAME = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        val SEGMENT = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
        val ID = Regex("^[A-Za-z0-9-]{1,64}$")
        val QUARANTINE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssSSS'Z'")
        const val MAX_QUARANTINE_SUFFIX = 1000
    }
}
