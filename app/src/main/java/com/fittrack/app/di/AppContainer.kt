package com.fittrack.app.di

import android.content.Context
import com.fittrack.app.core.DefaultDispatcherProvider
import com.fittrack.app.core.DispatcherProvider
import com.fittrack.app.data.repository.InMemoryStorageNotices
import com.fittrack.app.data.seed.StarterExercises
import com.fittrack.app.data.seed.StarterFoods
import com.fittrack.app.data.repository.JsonExerciseLibraryRepository
import com.fittrack.app.data.repository.JsonWorkoutRepository
import com.fittrack.app.domain.repository.ExerciseLibraryRepository
import com.fittrack.app.domain.repository.WorkoutRepository
import com.fittrack.app.data.repository.JsonFavouritesRepository
import com.fittrack.app.data.repository.JsonFoodLibraryRepository
import com.fittrack.app.data.repository.JsonFoodLogRepository
import com.fittrack.app.data.repository.JsonProfileRepository
import com.fittrack.app.data.repository.JsonSettingsRepository
import com.fittrack.app.data.repository.JsonWeightRepository
import com.fittrack.app.data.storage.StorageEnvironment
import com.fittrack.app.data.storage.StoragePaths
import com.fittrack.app.domain.calc.ProfileTargetsCalculator
import com.fittrack.app.domain.calc.TargetCalculator
import com.fittrack.app.domain.repository.FavouritesRepository
import com.fittrack.app.domain.repository.FoodLibraryRepository
import com.fittrack.app.domain.repository.FoodLogRepository
import com.fittrack.app.domain.repository.ProfileRepository
import com.fittrack.app.domain.repository.SettingsRepository
import com.fittrack.app.domain.repository.StorageNotices
import com.fittrack.app.domain.repository.WeightRepository
import com.fittrack.app.domain.usecase.CreateProfile
import com.fittrack.app.domain.usecase.IdGenerator
import com.fittrack.app.domain.usecase.RepairInitialWeight
import java.io.File
import java.time.Clock

/**
 * Manual dependency container (D-04). Android types stop here: everything it hands out is
 * plain Kotlin/JVM so it can be built with temporary directories in unit tests.
 *
 * Everything is lazy: creating the container touches no disk.
 *
 * [clock] uses the device time zone so `LocalDate.now(clock)` is the user's local date (ages,
 * "today" for measurements). Instants are zone-independent.
 */
class AppContainer(
    context: Context,
    val clock: Clock = Clock.systemDefaultZone(),
    val dispatchers: DispatcherProvider = DefaultDispatcherProvider(),
    val ids: IdGenerator = IdGenerator.Random,
    /** Storage root override for instrumented tests; production uses `filesDir/fittrack`. */
    storageRoot: File? = null,
) {
    private val root: File = storageRoot ?: File(context.applicationContext.filesDir, STORAGE_DIRECTORY)

    val storagePaths: StoragePaths by lazy { StoragePaths(root) }

    val storage: StorageEnvironment by lazy {
        StorageEnvironment(paths = storagePaths, dispatchers = dispatchers, clock = clock)
    }

    private val noticeChannel by lazy { InMemoryStorageNotices() }

    val storageNotices: StorageNotices get() = noticeChannel

    val profileRepository: ProfileRepository by lazy { JsonProfileRepository(storage, noticeChannel) }

    val weightRepository: WeightRepository by lazy { JsonWeightRepository(storage, noticeChannel) }

    val settingsRepository: SettingsRepository by lazy { JsonSettingsRepository(storage, noticeChannel) }

    val targetCalculator: TargetCalculator by lazy { TargetCalculator(clock) }

    val profileTargets: ProfileTargetsCalculator by lazy { ProfileTargetsCalculator(targetCalculator) }

    val createProfile: CreateProfile by lazy { CreateProfile(profileRepository, weightRepository, clock, ids) }

    val repairInitialWeight: RepairInitialWeight by lazy { RepairInitialWeight(profileRepository, weightRepository, clock, ids) }

    val foodLibraryRepository: FoodLibraryRepository by lazy { JsonFoodLibraryRepository(storage, noticeChannel) }

    val favouritesRepository: FavouritesRepository by lazy { JsonFavouritesRepository(storage, noticeChannel) }

    val foodLogRepository: FoodLogRepository by lazy { JsonFoodLogRepository(storage, noticeChannel) }

    val exerciseLibraryRepository: ExerciseLibraryRepository by lazy { JsonExerciseLibraryRepository(storage, noticeChannel) }

    val workoutRepository: WorkoutRepository by lazy { JsonWorkoutRepository(storage, noticeChannel) }

    /** Writes the starter food library only when no library file exists yet. */
    suspend fun seedStarterFoods() {
        foodLibraryRepository.seedIfMissing(StarterFoods.library)
        exerciseLibraryRepository.seedIfMissing(StarterExercises.library)
    }

    companion object {
        const val STORAGE_DIRECTORY = "fittrack"
    }
}
