package com.fittrack.app

import android.app.Application
import com.fittrack.app.di.AppContainer

class FitTrackApp : Application() {
    /** Created lazily; building it performs no I/O. */
    val container: AppContainer by lazy { AppContainer(this) }
}
