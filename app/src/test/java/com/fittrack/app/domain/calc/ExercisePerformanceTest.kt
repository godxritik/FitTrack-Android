package com.fittrack.app.domain.calc

import com.fittrack.app.domain.required

import com.fittrack.app.domain.DomainFixtures
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.ExerciseRef
import com.fittrack.app.domain.model.workout.EquipmentType
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.model.workout.WorkoutSet
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ExercisePerformanceTest {

    private fun entry(
        id: String,
        date: LocalDate,
        sets: List<WorkoutSet>,
        category: ExerciseCategory = ExerciseCategory.WEIGHTED,
        exerciseId: String? = "bench",
        name: String = "Bench press",
        loggedAt: Instant = DomainFixtures.now,
    ) = WorkoutEntry(
        id = id, date = date, loggedAt = loggedAt, zoneId = "Asia/Kolkata", bodyPart = BodyPart.CHEST,
        exercise = ExerciseRef(exerciseId, name, category, EquipmentType.BARBELL), sets = sets,
    )

    private fun kg(index: Int, reps: Int, kg: Double) = WorkoutSet(index, reps, kg, WeightUnit.KG)

    private val today = DomainFixtures.today

    @Test
    fun weightedSummaryCountsSetsRepsMaxAndVolume() {
        val e = entry("w", today, listOf(kg(1, 10, 60.0), kg(2, 8, 70.0), kg(3, 6, 80.0)))
        val s = ExercisePerformanceCalculator.summarize(e)
        assertEquals(3, s.totalSets)
        assertEquals(24, s.totalReps)
        assertEquals(80.0, s.maxLoadKg.required(), 0.0)
        assertEquals(600.0 + 560.0 + 480.0, s.volumeKg.required(), 1e-9)
        assertEquals(3, s.bestSet.required().index)
    }

    @Test
    fun poundsAreConvertedForVolumeWithoutChangingStoredSets() {
        val lbSet = WorkoutSet(1, reps = 10, weight = 100.0, weightUnit = WeightUnit.LB)
        val e = entry("lb", today, listOf(lbSet))
        val s = ExercisePerformanceCalculator.summarize(e)
        assertEquals(100.0 * 0.45359237 * 10, s.volumeKg.required(), 1e-9)
        assertEquals(WeightUnit.LB, e.sets.single().weightUnit)
        assertEquals(100.0, e.sets.single().weight.required(), 0.0)
    }

    @Test
    fun bestSetTieBreaksOnRepsThenLowerIndex() {
        val byReps = ExercisePerformanceCalculator.summarize(entry("a", today, listOf(kg(1, 6, 80.0), kg(2, 8, 80.0))))
        assertEquals(2, byReps.bestSet.required().index)
        val byIndex = ExercisePerformanceCalculator.summarize(entry("b", today, listOf(kg(2, 8, 80.0), kg(1, 8, 80.0))))
        assertEquals(1, byIndex.bestSet.required().index)
    }

    @Test
    fun variableWeightsAreKeptPerSetNotAveraged() {
        val sets = listOf(kg(1, 5, 100.0), kg(2, 5, 90.0), kg(3, 5, 80.0))
        val e = entry("v", today, sets)
        assertEquals(sets, e.sets)
        assertEquals(1350.0, ExercisePerformanceCalculator.summarize(e).volumeKg.required(), 1e-9)
    }

    @Test
    fun bodyweightExercisesHaveNoVolumeAndOnlyAddedLoadIsRanked() {
        val plain = ExercisePerformanceCalculator.summarize(
            entry("bw", today, listOf(WorkoutSet(1, reps = 12), WorkoutSet(2, reps = 10)), ExerciseCategory.BODYWEIGHT),
        )
        assertEquals(22, plain.totalReps)
        assertNull(plain.volumeKg)
        assertNull(plain.maxLoadKg)
        val weighted = ExercisePerformanceCalculator.summarize(
            entry("bw2", today, listOf(WorkoutSet(1, reps = 8, weight = 10.0, weightUnit = WeightUnit.KG)), ExerciseCategory.BODYWEIGHT),
        )
        assertEquals(10.0, weighted.maxLoadKg.required(), 0.0)
        assertNull(weighted.volumeKg)
    }

    @Test
    fun assistedAndCardioHaveNoLoadRankingOrVolume() {
        val assisted = ExercisePerformanceCalculator.summarize(
            entry("as", today, listOf(WorkoutSet(1, reps = 10, weight = 20.0, weightUnit = WeightUnit.KG)), ExerciseCategory.ASSISTED),
        )
        assertNull(assisted.volumeKg)
        assertNull(assisted.maxLoadKg)
        assertNull(assisted.bestSet)
        val cardio = ExercisePerformanceCalculator.summarize(entry("c", today, emptyList(), ExerciseCategory.CARDIO))
        assertEquals(0, cardio.totalSets)
        assertNull(cardio.volumeKg)
    }

    @Test
    fun previousSessionIsTheLatestEarlierSameExercise() {
        val older = entry("old", today.minusDays(7), listOf(kg(1, 8, 60.0)))
        val recent = entry("recent", today.minusDays(3), listOf(kg(1, 8, 65.0)))
        val sameDay = entry("same", today, listOf(kg(1, 8, 70.0)))
        val other = entry("other", today.minusDays(1), listOf(kg(1, 8, 999.0)), exerciseId = "squat", name = "Squat")
        val previous = ExercisePerformanceCalculator.previousSession(
            listOf(older, recent, sameDay, other), DomainFixtures.exerciseRef(id = "bench"), today,
        )
        assertSame(recent, previous)
    }

    @Test
    fun previousSessionIsNullWhenNothingMatches() {
        assertNull(ExercisePerformanceCalculator.previousSession(emptyList(), DomainFixtures.exerciseRef(), today))
    }

    @Test
    fun exercisesMatchByNameWhenIdsAreMissing() {
        val logged = entry("n", today.minusDays(2), listOf(kg(1, 5, 50.0)), exerciseId = null, name = "  Bench press ")
        val found = ExercisePerformanceCalculator.previousSession(
            listOf(logged), DomainFixtures.exerciseRef(id = null, name = "Bench press"), today,
        )
        assertSame(logged, found)
    }
}
