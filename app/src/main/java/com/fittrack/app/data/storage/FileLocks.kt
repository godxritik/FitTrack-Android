package com.fittrack.app.data.storage

import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Per-file coordination shared by every store that targets the same canonical file.
 *
 * Guarantees
 * - One [Mutex] per canonical path: stores created independently for the same file serialize
 *   against each other, while different files run concurrently.
 * - Waiting for a lock is cancellable; a cancelled waiter never holds or leaks the lock.
 * - The registry holds entries through weak references, and stores hold their entry strongly.
 *   So the registry cannot grow without bound (entries disappear once no store uses them),
 *   yet two live stores for one file always see the same entry (same mutex, same cache).
 *
 * Limitations (intentional, documented)
 * - **In-process only.** A [Mutex] gives no protection against another process or thread-less
 *   writers (`adb`, another app instance in a different process). FitTrack is single-process
 *   and `filesDir` is app-private; no cross-process lock is claimed.
 * - **Not reentrant.** Calling a store operation from inside a store's `update` transform (or
 *   [withLock]) on the same file deadlocks. Stores never call other stores while locked.
 * - Multi-file operations must use [withLocks], which acquires in sorted canonical-path order
 *   so two multi-file operations cannot deadlock each other.
 */
class FileLocks {

    /** Shared state for one canonical file. Internal to the storage package. */
    class Entry internal constructor(internal val key: String) {
        internal val mutex = Mutex()

        /** Last committed state, shared by all stores of this file. Only mutated while locked. */
        internal val published = MutableStateFlow<Published>(Published.Unknown)

        /** Guarded by [mutex]. */
        internal var orphansSwept = false

        /** Guarded by [mutex]; content hash -> quarantine file name of corrupted data already copied (avoids duplicate copies on repeated reads). */
        internal val quarantinedByHash = HashMap<Int, String>()
    }

    internal sealed interface Published {
        data object Unknown : Published
        data object Absent : Published
        data class Present(val value: Any?) : Published
    }

    private val registry = HashMap<String, WeakReference<Entry>>()
    private var lookups = 0

    /** Entry for [file]. Callers must keep a strong reference for as long as they use it. */
    fun entryFor(file: File): Entry {
        val key = try {
            file.canonicalPath
        } catch (e: IOException) {
            throw StorageException.InvalidPath("path cannot be resolved")
        }
        synchronized(registry) {
            if (++lookups % PURGE_INTERVAL == 0) registry.values.removeAll { it.get() == null }
            registry[key]?.get()?.let { return it }
            return Entry(key).also { registry[key] = WeakReference(it) }
        }
    }

    /** Runs [block] holding the lock for [file]. */
    suspend fun <R> withLock(file: File, block: suspend () -> R): R = entryFor(file).mutex.withLock { block() }

    /** Runs [block] holding the locks of all [files] (deduplicated, acquired in sorted order). */
    suspend fun <R> withLocks(files: Collection<File>, block: suspend () -> R): R {
        val entries = files.map { entryFor(it) }.distinctBy { it.key }.sortedBy { it.key }
        return acquire(entries, 0, block)
    }

    private suspend fun <R> acquire(entries: List<Entry>, index: Int, block: suspend () -> R): R =
        if (index == entries.size) block() else entries[index].mutex.withLock { acquire(entries, index + 1, block) }

    /**
     * Forgets cached state for [file]. Must be called (while holding the lock, or when no store
     * operation is running) after anything outside the stores changes the file, e.g. a restore
     * that swaps the whole directory in M11.
     */
    fun invalidate(file: File) {
        entryFor(file).published.value = Published.Unknown
    }

    internal fun registrySize(): Int = synchronized(registry) { registry.size }

    private companion object {
        const val PURGE_INTERVAL = 64
    }
}
