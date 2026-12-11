package com.fittrack.app.data.repository

import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.model.settings.AppSettings
import com.fittrack.app.domain.model.settings.ThemePreference
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.units.HeightUnit
import com.fittrack.app.testing.TestGraph
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WeightAndSettingsRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun entry(g: TestGraph, id: String, date: LocalDate, kg: Double) = WeightEntry(id, date, kg, g.clock.instant(), g.clock.instant())

    private suspend fun log(g: TestGraph) = (g.weights.get() as DocumentState.Available).value

    // ---------------- weight ----------------

    @Test
    fun addEditDeleteAndPersist() = runTest {
        val g = TestGraph(tmp.root)
        val today = g.clock.today
        assertTrue(g.weights.add(entry(g, "a", today.minusDays(3), 80.0)) is DataResult.Ok)
        assertTrue(g.weights.add(entry(g, "b", today, 79.0)) is DataResult.Ok)
        g.clock.advance(Duration.ofMinutes(10))
        val edited = (g.weights.edit(entry(g, "a", today.minusDays(4), 80.5)) as DataResult.Ok).value
        assertEquals(today.minusDays(4), edited.date)
        assertEquals(g.clock.instant(), edited.updatedAt)
        assertTrue(edited.createdAt.isBefore(edited.updatedAt))
        assertTrue(g.weights.delete("b") is DataResult.Ok)
        val restored = (g.restarted().weights.get() as DocumentState.Available).value
        assertEquals(listOf("a"), restored.entries.map { it.id })
        assertEquals(80.5, restored.entries.single().weightKg, 0.0)
    }

    @Test
    fun sameDateIsAConflictAndNeverOverwrites() = runTest {
        val g = TestGraph(tmp.root)
        val today = g.clock.today
        g.weights.add(entry(g, "a", today, 80.0))
        assertEquals(DataErrorKind.CONFLICT, (g.weights.add(entry(g, "b", today, 70.0)) as DataResult.Err).error.kind)
        g.weights.add(entry(g, "c", today.minusDays(1), 81.0))
        assertEquals(DataErrorKind.CONFLICT, (g.weights.edit(entry(g, "c", today, 70.0)) as DataResult.Err).error.kind)
        assertEquals(setOf(80.0, 81.0), log(g).entries.map { it.weightKg }.toSet())
    }

    @Test
    fun futureDatesAndInvalidWeightsAreRejected() = runTest {
        val g = TestGraph(tmp.root)
        val future = g.weights.add(entry(g, "f", g.clock.today.plusDays(1), 80.0)) as DataResult.Err
        assertEquals(DataErrorKind.INVALID, future.error.kind)
        assertEquals("date", future.error.issues.single().field)
        assertEquals(DataErrorKind.INVALID, (g.weights.add(entry(g, "x", g.clock.today, 5.0)) as DataResult.Err).error.kind)
        assertEquals(DocumentState.Missing, g.weights.get())
    }

    @Test
    fun historicalMeasurementsAreAllowedAndDoNotBecomeCurrent() = runTest {
        val g = TestGraph(tmp.root)
        val today = g.clock.today
        g.weights.add(entry(g, "now", today, 78.0))
        g.weights.add(entry(g, "old", today.minusYears(1), 95.0))
        assertEquals("now", log(g).latest()?.id)
    }

    @Test
    fun lastRemainingMeasurementCannotBeDeletedAndUnknownIdIsNotFound() = runTest {
        val g = TestGraph(tmp.root)
        g.weights.add(entry(g, "only", g.clock.today, 78.0))
        assertEquals(DataErrorKind.CONFLICT, (g.weights.delete("only") as DataResult.Err).error.kind)
        assertEquals(DataErrorKind.NOT_FOUND, (g.weights.delete("nope") as DataResult.Err).error.kind)
        assertEquals(DataErrorKind.NOT_FOUND, (g.weights.edit(entry(g, "nope", g.clock.today.minusDays(9), 78.0)) as DataResult.Err).error.kind)
        assertEquals(1, log(g).entries.size)
    }

    @Test
    fun initializeIfMissingCreatesOnceAndNeverTouchesExistingHistory() = runTest {
        val g = TestGraph(tmp.root)
        assertEquals(DataResult.Ok(true), g.weights.initializeIfMissing(entry(g, "i", g.clock.today, 80.0)))
        assertEquals(DataResult.Ok(false), g.weights.initializeIfMissing(entry(g, "j", g.clock.today.minusDays(1), 99.0)))
        assertEquals(listOf("i"), log(g).entries.map { it.id })
    }

    @Test
    fun concurrentAddsOnDifferentDatesLoseNothing() = runBlocking {
        val g = TestGraph(tmp.root, io = Dispatchers.IO)
        val today = g.clock.today
        (0 until 40).map { i -> async(Dispatchers.Default) { g.weights.add(entry(g, "e$i", today.minusDays(i.toLong()), 70.0 + i)) } }.awaitAll()
        assertEquals(40, log(g).entries.size)
    }

    @Test
    fun corruptedHistoryIsReportedAndNotOverwrittenByAdd() = runTest {
        val g = TestGraph(tmp.root)
        g.file("weight_log.json").writeText("garbage")
        assertEquals(DataErrorKind.CORRUPTED, (g.weights.get() as DocumentState.Failed).error.kind)
        assertEquals(DataErrorKind.CORRUPTED, (g.weights.add(entry(g, "a", g.clock.today, 80.0)) as DataResult.Err).error.kind)
        assertEquals(DataErrorKind.CORRUPTED, (g.weights.initializeIfMissing(entry(g, "a", g.clock.today, 80.0)) as DataResult.Err).error.kind)
        assertEquals("garbage", g.file("weight_log.json").readText())
    }

    // ---------------- settings ----------------

    @Test
    fun missingSettingsAreDefaultsAndNothingIsWritten() = runTest {
        val g = TestGraph(tmp.root)
        val first = g.settings.observe().first { it !is DocumentState.Loading }
        assertEquals(DocumentState.Available(AppSettings()), first)
        assertFalse(g.file("settings.json").exists())
    }

    @Test
    fun settingsPersistAcrossRestarts() = runTest {
        val g = TestGraph(tmp.root)
        g.settings.update { it.copy(theme = ThemePreference.DARK, weightUnit = WeightUnit.LB, heightUnit = HeightUnit.FT_IN) }
        val restored = g.restarted().settings.observe().first { it !is DocumentState.Loading }
        assertEquals(DocumentState.Available(AppSettings(ThemePreference.DARK, WeightUnit.LB, HeightUnit.FT_IN)), restored)
    }

    @Test
    fun corruptedSettingsAreNotSilentlyReplacedButCanBeResetExplicitly() = runTest {
        val g = TestGraph(tmp.root)
        g.file("settings.json").writeText("nope")
        assertEquals(DataErrorKind.CORRUPTED, (g.settings.update { it.copy(theme = ThemePreference.DARK) } as DataResult.Err).error.kind)
        assertEquals("nope", g.file("settings.json").readText())
        assertEquals(DataResult.Ok(AppSettings()), g.settings.resetUnreadable())
        assertTrue(g.settings.update { it.copy(theme = ThemePreference.LIGHT) } is DataResult.Ok)
    }

    @Test
    fun newerSettingsVersionIsNeverOverwritten() = runTest {
        val g = TestGraph(tmp.root)
        val newer = """{"schemaVersion":3,"theme":"DARK"}"""
        g.file("settings.json").writeText(newer)
        assertEquals(DataErrorKind.UNSUPPORTED_VERSION, (g.settings.update { it } as DataResult.Err).error.kind)
        assertEquals(DataErrorKind.UNSUPPORTED_VERSION, (g.settings.resetUnreadable() as DataResult.Err).error.kind)
        assertEquals(newer, g.file("settings.json").readText())
    }
}
