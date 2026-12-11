package com.fittrack.app

import android.app.Application
import androidx.annotation.VisibleForTesting
import com.fittrack.app.di.AppContainer

class FitTrackApp : Application() {

    private val defaultContainer: AppContainer by lazy { AppContainer(this) }

    @Volatile
    private var testContainer: AppContainer? = null

    /** Created lazily; building it performs no I/O. */
    val container: AppContainer get() = testContainer ?: defaultContainer

    /**
     * Instrumented tests only: use a container with its own storage root, so tests never touch
     * real user data. Pass null to restore the default container.
     */
    @VisibleForTesting
    fun replaceContainerForTesting(container: AppContainer?) {
        testContainer = container
    }
}
