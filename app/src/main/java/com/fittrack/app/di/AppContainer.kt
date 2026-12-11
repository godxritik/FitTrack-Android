package com.fittrack.app.di

import android.content.Context
import com.fittrack.app.core.DefaultDispatcherProvider
import com.fittrack.app.core.DispatcherProvider
import com.fittrack.app.data.storage.StorageEnvironment
import com.fittrack.app.data.storage.StoragePaths
import java.io.File
import java.time.Clock

/**
 * Manual dependency container (D-04). Android types stop here: everything it hands out is
 * plain Kotlin/JVM so it can be built with temporary directories in unit tests.
 *
 * Everything is lazy: creating the container touches no disk. Directories are created by
 * `storagePaths.ensureDirectories()` when the first store is needed.
 */
class AppContainer(
    context: Context,
    val clock: Clock = Clock.systemUTC(),
    val dispatchers: DispatcherProvider = DefaultDispatcherProvider(),
) {
    private val filesDir: File = context.applicationContext.filesDir

    /** `filesDir/fittrack` — the only place persistent app data lives. */
    val storagePaths: StoragePaths by lazy { StoragePaths(File(filesDir, STORAGE_DIRECTORY)) }

    val storage: StorageEnvironment by lazy {
        StorageEnvironment(paths = storagePaths, dispatchers = dispatchers, clock = clock)
    }

    companion object {
        const val STORAGE_DIRECTORY = "fittrack"
    }
}
