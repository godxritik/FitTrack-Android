package com.fittrack.app.domain.usecase

import com.fittrack.app.data.storage.FaultyFileOps
import com.fittrack.app.data.storage.SimulatedCrash
import com.fittrack.app.domain.calc.WeightSource
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.testing.TestGraph
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Profile and weight history live in separate files; these tests cover interrupted operations. */
class ProfileWeightConsistencyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun createProfileRecordsTheStartingWeightAsTheFirstMeasurement() = runTest {
        val g = TestGraph(tmp.root)
        val outcome = (g.createProfile(g.profile(weightKg = 82.5)) as DataResult.Ok).value
        assertTrue(outcome.initialWeightRecorded)
        val log = (g.weights.get() as DocumentState.Available).value
        assertEquals(82.5, log.entries.single().weightKg, 0.0)
        assertEquals(g.clock.today, log.entries.single().date)
    }

    @Test
    fun failedWeightWriteLeavesAValidProfileThatFallsBackToItsStartingWeight() = runTest {
        val faulty = FaultyFileOps()
        val g = TestGraph(tmp.root, ops = faulty)
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED, matches = { it.name.startsWith("weight_log.json") })
        val outcome = (g.createProfile(g.profile(weightKg = 82.5)) as DataResult.Ok).value
        assertFalse(outcome.initialWeightRecorded)
        val restarted = g.restarted()
        val profile = (restarted.profiles.get() as DocumentState.Available).value
        assertEquals(DocumentState.Missing, restarted.weights.get())
        val effective = restarted.profileTargets.effectiveWeight(profile, null)
        assertEquals(82.5, effective.kg, 0.0)
        assertEquals(WeightSource.PROFILE_BASELINE, effective.source)
    }

    @Test
    fun crashBetweenTheTwoWritesIsRepairedAtNextStartOnTheCreationDate() = runTest {
        val faulty = FaultyFileOps()
        val g = TestGraph(tmp.root, ops = faulty)
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED, error = { SimulatedCrash() }, matches = { it.name.startsWith("weight_log.json") })
        try {
            g.createProfile(g.profile(weightKg = 82.5))
            fail("expected simulated crash")
        } catch (_: SimulatedCrash) {
            // process "died" after profile.json was committed
        }
        g.clock.advance(Duration.ofDays(2)) // app reopened two days later
        val restarted = g.restarted()
        assertTrue(restarted.repairInitialWeight())
        val entry = (restarted.weights.get() as DocumentState.Available).value.entries.single()
        assertEquals(82.5, entry.weightKg, 0.0)
        assertEquals(LocalDate.of(2026, 12, 11), entry.date) // the profile's creation date, not "today"
        assertFalse(restarted.repairInitialWeight()) // idempotent
    }

    @Test
    fun repairNeverTouchesAnExistingOrUnreadableHistory() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile())
        g.file("weight_log.json").writeText("garbage")
        assertFalse(g.repairInitialWeight())
        assertEquals("garbage", g.file("weight_log.json").readText())
    }

    @Test
    fun repairDoesNothingWithoutAProfile() = runTest {
        val g = TestGraph(tmp.root)
        assertFalse(g.repairInitialWeight())
        assertEquals(DocumentState.Missing, g.weights.get())
    }

    @Test
    fun creatingAProfileKeepsAnExistingHistory() = runTest {
        val g = TestGraph(tmp.root)
        val old = WeightEntry("old", g.clock.today.minusDays(20), 90.0, g.clock.instant(), g.clock.instant())
        g.weights.add(old)
        val outcome = (g.createProfile(g.profile(weightKg = 80.0)) as DataResult.Ok).value
        assertFalse(outcome.initialWeightRecorded) // Ok(false): history existed and was left alone
        assertEquals(listOf(old), (g.weights.get() as DocumentState.Available).value.entries)
    }

    @Test
    fun newMeasurementChangesAutomaticTargetButNotManualTarget() = runTest {
        val g = TestGraph(tmp.root)
        g.createProfile(g.profile(weightKg = 80.0))
        val profile = (g.profiles.get() as DocumentState.Available).value
        suspend fun history() = (g.weights.get() as DocumentState.Available).value
        val before = g.profileTargets.summarize(profile, history()).active?.calorieTarget ?: 0.0

        g.clock.advance(Duration.ofDays(1)) // a newer measurement, the next day
        assertTrue(g.weights.add(WeightEntry("next", g.clock.today, 70.0, g.clock.instant(), g.clock.instant())) is DataResult.Ok)
        val after = g.profileTargets.summarize(profile, history()).active?.calorieTarget ?: 0.0
        // BMR drops 10 kcal per kg (Mifflin–St Jeor) → 100 kcal × 1.55 activity multiplier.
        assertEquals(155.0, before - after, 1e-9)

        val manual = profile.copy(calorieMode = com.fittrack.app.domain.model.profile.TargetMode.MANUAL, manualCalorieTarget = 2222.0)
        assertEquals(2222.0, g.profileTargets.summarize(manual, history()).active?.calorieTarget ?: 0.0, 0.0)
    }
}
