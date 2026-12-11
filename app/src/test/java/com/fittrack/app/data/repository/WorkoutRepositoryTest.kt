package com.fittrack.app.data.repository

import com.fittrack.app.data.seed.StarterExercises
import com.fittrack.app.domain.calc.CompendiumMet
import com.fittrack.app.domain.calc.WorkoutEntryFactory
import com.fittrack.app.domain.calc.WorkoutRequest
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.EquipmentType
import com.fittrack.app.domain.model.workout.Exercise
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.ExerciseRef
import com.fittrack.app.domain.model.workout.Intensity
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.model.workout.WorkoutSet
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DataResult
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.testing.TestGraph
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** M6 persistence: exercise library, workout sessions with per-set values, and edit/delete. */
class WorkoutRepositoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private val bench = ExerciseRef("starter-bench-barbell", "Barbell bench press", ExerciseCategory.WEIGHTED, EquipmentType.BARBELL, CompendiumMet.RESISTANCE_MULTIPLE)

    /** Builds an entry through the real M2 factory, so the stored calorie snapshot is the one the app saves. */
    private fun entry(g: TestGraph, id: String, sets: List<WorkoutSet>, date: LocalDate = g.clock.today): WorkoutEntry {
        val request = WorkoutRequest(
            id = id, date = date, loggedAt = g.clock.instant(), zoneId = zone.id, bodyPart = BodyPart.CHEST,
            exercise = bench, sets = sets, measuredDurationMin = 30.0, sessionDurationMin = null,
            restSec = 90, intensity = Intensity.MODERATE, rpe = null, notes = null,
        )
        return (WorkoutEntryFactory.create(request, bodyWeightKg = 80.0, calorieMode = CalorieMode.NET) as CalcResult.Success).value
    }

    @Test
    fun exerciseLibraryPersistsAndSeedsOnce() = runTest {
        val g = TestGraph(tmp.root)
        assertEquals(DataResult.Ok(true), g.exercises.seedIfMissing(StarterExercises.library))
        assertEquals(DataResult.Ok(false), g.exercises.seedIfMissing(StarterExercises.library))
        val custom = Exercise(
            id = "custom-1", name = "Cable pallof press", primaryBodyPart = BodyPart.ABS_CORE,
            category = ExerciseCategory.WEIGHTED, equipment = EquipmentType.CABLE, compendium = CompendiumMet.CALISTHENICS_LIGHT,
        )
        assertTrue(g.exercises.save(custom) is DataResult.Ok)

        val restored = g.restarted().exercises.observe().first { it is DocumentState.Available } as DocumentState.Available
        assertEquals(StarterExercises.library.exercises.size + 1, restored.value.exercises.size)
        assertEquals(CompendiumMet.CALISTHENICS_LIGHT, restored.value.exercises.first { it.id == "custom-1" }.compendium)

        assertTrue(g.exercises.delete("custom-1") is DataResult.Ok)
        assertEquals(DataErrorKind.NOT_FOUND, (g.exercises.delete("custom-1") as DataResult.Err).error.kind)
    }

    @Test
    fun workoutSessionKeepsDifferentWeightsAndRepetitionsPerSet() = runTest {
        val g = TestGraph(tmp.root)
        val sets = listOf(
            WorkoutSet(index = 1, reps = 10, weight = 60.0, weightUnit = WeightUnit.KG),
            WorkoutSet(index = 2, reps = 8, weight = 65.0, weightUnit = WeightUnit.KG),
            WorkoutSet(index = 3, reps = 6, weight = 70.0, weightUnit = WeightUnit.LB),
        )
        val saved = entry(g, "w1", sets)
        assertTrue(g.workouts.add(saved) is DataResult.Ok)

        val restored = g.restarted().workouts.observeDay(g.clock.today).first { it is DocumentState.Available } as DocumentState.Available
        val block = restored.value.entries.single()
        assertEquals(sets, block.sets)
        assertEquals(saved.calories?.netKcal, block.calories?.netKcal)
        assertEquals(1, g.restarted().workouts.allEntries().size)
    }

    @Test
    fun workoutBlockCanBeEditedAndDeleted() = runTest {
        val g = TestGraph(tmp.root)
        g.workouts.add(entry(g, "w2", listOf(WorkoutSet(1, 10, 60.0, WeightUnit.KG))))

        val edited = entry(g, "w2", listOf(WorkoutSet(1, 12, 50.0, WeightUnit.KG), WorkoutSet(2, 12, 50.0, WeightUnit.KG)))
        assertTrue(g.workouts.replace(edited) is DataResult.Ok)
        val afterEdit = g.restarted().workouts.observeDay(g.clock.today).first { it is DocumentState.Available } as DocumentState.Available
        assertEquals(edited.sets, afterEdit.value.entries.single().sets)

        assertTrue(g.workouts.delete(g.clock.today, "w2") is DataResult.Ok)
        assertEquals(DataErrorKind.NOT_FOUND, (g.workouts.delete(g.clock.today, "w2") as DataResult.Err).error.kind)
        assertTrue(g.workouts.allEntries().isEmpty())
    }
}
