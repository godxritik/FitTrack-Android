@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.fittrack.app.testing

import com.fittrack.app.core.DispatcherProvider
import com.fittrack.app.data.repository.InMemoryStorageNotices
import com.fittrack.app.data.repository.JsonFavouritesRepository
import com.fittrack.app.data.repository.JsonFoodLibraryRepository
import com.fittrack.app.data.repository.JsonFoodLogRepository
import com.fittrack.app.data.repository.JsonExerciseLibraryRepository
import com.fittrack.app.data.repository.JsonWorkoutRepository
import com.fittrack.app.data.repository.JsonProfileRepository
import com.fittrack.app.data.repository.JsonSettingsRepository
import com.fittrack.app.data.repository.JsonWeightRepository
import com.fittrack.app.data.storage.FileLocks
import com.fittrack.app.data.storage.FileOps
import com.fittrack.app.data.storage.JvmFileOps
import com.fittrack.app.data.storage.StorageEnvironment
import com.fittrack.app.data.storage.StoragePaths
import com.fittrack.app.domain.calc.ProfileTargetsCalculator
import com.fittrack.app.domain.calc.TargetCalculator
import com.fittrack.app.domain.model.profile.ActivityLevel
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.usecase.CreateProfile
import com.fittrack.app.domain.usecase.IdGenerator
import com.fittrack.app.domain.usecase.RepairInitialWeight
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description

/** Clock that tests can move forward. Zone is India so local-date handling is exercised. */
class MutableClock(
    private var now: Instant = Instant.parse("2026-12-11T06:30:00Z"),
    private val zoneId: ZoneId = ZoneId.of("Asia/Kolkata"),
) : Clock() {
    override fun getZone(): ZoneId = zoneId
    override fun withZone(zone: ZoneId): Clock = MutableClock(now, zone)
    override fun instant(): Instant = now
    fun advance(duration: Duration) {
        now = now.plus(duration)
    }
    val today: LocalDate get() = LocalDate.now(this)
}

class SequentialIds(private val prefix: String = "id") : IdGenerator {
    private var next = 0
    override fun newId(): String = "$prefix-${++next}"
}

private class TestDispatchers(override val io: CoroutineDispatcher) : DispatcherProvider {
    override val default: CoroutineDispatcher = io
}

/**
 * Real repositories and use cases over a temporary directory, wired like AppContainer but without
 * Android. Create a second graph over the same directory to simulate an app restart.
 */
class TestGraph(
    val dir: File,
    val clock: MutableClock = MutableClock(),
    val ops: FileOps = JvmFileOps(),
    io: CoroutineDispatcher = UnconfinedTestDispatcher(),
    val ids: SequentialIds = SequentialIds(),
) {
    val paths = StoragePaths(File(dir, "fittrack")).also { it.ensureDirectories() }
    val env = StorageEnvironment(paths, TestDispatchers(io), clock, FileLocks(), ops)
    val notices = InMemoryStorageNotices()
    val profiles = JsonProfileRepository(env, notices)
    val weights = JsonWeightRepository(env, notices)
    val settings = JsonSettingsRepository(env, notices)
    val targetCalculator = TargetCalculator(clock)
    val profileTargets = ProfileTargetsCalculator(targetCalculator)
    val createProfile = CreateProfile(profiles, weights, clock, ids)
    val repairInitialWeight = RepairInitialWeight(profiles, weights, clock, ids)
    val foods = JsonFoodLibraryRepository(env, notices)
    val favourites = JsonFavouritesRepository(env, notices)
    val foodLog = JsonFoodLogRepository(env, notices)
    val exercises = JsonExerciseLibraryRepository(env, notices)
    val workouts = JsonWorkoutRepository(env, notices)

    fun file(name: String): File = paths.topLevel(name)

    fun restarted(ops: FileOps = JvmFileOps()) = TestGraph(dir, clock, ops, ids = ids)

    /** A valid adult profile: male, 30 years on the test date, 178 cm, 80 kg, moderately active. */
    fun profile(
        sex: Sex = Sex.MALE,
        weightKg: Double = 80.0,
        goal: Goal = Goal.MAINTAIN,
        mode: TargetMode = TargetMode.AUTO,
        manual: Double? = null,
        birthDate: LocalDate = LocalDate.of(1996, 12, 11),
        id: String = "profile-1",
    ) = Profile(
        id = id, name = "Ravi", birthDate = birthDate, sex = sex, heightCm = 178.0, weightKg = weightKg,
        activityLevel = ActivityLevel.MODERATE, goal = goal, calorieMode = mode, manualCalorieTarget = manual,
        createdAt = clock.instant(), updatedAt = clock.instant(),
    )
}

/** Sets Dispatchers.Main for ViewModel tests. */
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)
    override fun finished(description: Description) = Dispatchers.resetMain()
}

fun <T : Any> T?.must(): T = requireNotNull(this) { "expected a value" }
