package com.fittrack.app.domain.calc

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.model.workout.BodyPart
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.DurationSource
import com.fittrack.app.domain.model.workout.EquipmentType
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.ExerciseRef
import com.fittrack.app.domain.model.workout.Intensity
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.WorkoutEntry
import com.fittrack.app.domain.model.workout.WorkoutSet
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** M6 calorie expenditure (Compendium MET, gross and net, measured vs estimated) and progressive overload. */
class WorkoutMetAndOverloadTest {

    private val estimator = MetCalorieEstimator()
    private val today = LocalDate.of(2026, 12, 11)
    private val bench = ExerciseRef("starter-bench-barbell", "Barbell bench press", ExerciseCategory.WEIGHTED, EquipmentType.BARBELL, CompendiumMet.RESISTANCE_MULTIPLE)

    private fun block(id: String, date: LocalDate, ref: ExerciseRef, sets: List<WorkoutSet>) = WorkoutEntry(
        id = id, date = date, loggedAt = Instant.parse("${date}T06:00:00Z"), zoneId = "Asia/Kolkata",
        bodyPart = BodyPart.CHEST, exercise = ref, sets = sets,
    )

    @Test
    fun grossAndNetCaloriesUseTheCompendiumMetAndDuration() {
        // 8.5 MET running for 30 min at 80 kg: gross = 8.5 × 3.5 × 80 / 200 × 30 = 357; net uses 7.5 MET = 315.
        val request = EstimateRequest(
            category = ExerciseCategory.CARDIO, intensity = Intensity.MODERATE, bodyWeightKg = 80.0,
            mode = CalorieMode.GROSS, measuredMinutes = 30.0, activity = CompendiumMet.RUN_5_MPH,
        )
        val gross = (estimator.estimate(request) as CalcResult.Success).value
        val net = (estimator.estimate(request.copy(mode = CalorieMode.NET)) as CalcResult.Success).value
        assertEquals(357.0, gross.grossKcal, 1e-9)
        assertEquals(315.0, net.netKcal, 1e-9)
        assertEquals(315.0, net.kcal, 1e-9)
        assertEquals("12030", gross.activityCode)
        assertEquals(CompendiumMet.VERSION, gross.metTableVersion)
    }

    @Test
    fun measuredAndEstimatedDurationsAreLabelledAndLiftedWeightDoesNotChangeCalories() {
        val measured = (estimator.estimate(
            EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 80.0, CalorieMode.NET, measuredMinutes = 50.0, activity = CompendiumMet.RESISTANCE_MULTIPLE),
        ) as CalcResult.Success).value
        assertEquals(DurationSource.MEASURED, measured.durationSource)
        assertEquals(50.0, measured.durationHours * 60, 1e-9)

        // 3 sets of 10 reps at 3 s per rep plus 2 rests of 90 s = 270 s = 4.5 min. Rest is included (resistance basis).
        fun estimateWithLoad(kg: Double) = (estimator.estimate(
            EstimateRequest(
                ExerciseCategory.WEIGHTED, Intensity.MODERATE, 80.0, CalorieMode.NET, restSec = 90, activity = CompendiumMet.RESISTANCE_MULTIPLE,
                sets = (1..3).map { WorkoutSet(index = it, reps = 10, weight = kg, weightUnit = WeightUnit.KG) },
            ),
        ) as CalcResult.Success).value
        val light = estimateWithLoad(20.0)
        val heavy = estimateWithLoad(100.0)
        assertEquals(DurationSource.ESTIMATED, light.durationSource)
        assertEquals(4.5, light.durationHours * 60, 1e-9)
        // Duration comes from reps and rest only; the same duration gives the same calories at any load.
        assertEquals(light.netKcal, heavy.netKcal, 1e-9)
    }

    @Test
    fun previousSessionIsTheLatestEarlierOneForTheSameExercise() {
        val older = block("old", today.minusDays(14), bench, listOf(WorkoutSet(1, 10, 60.0, WeightUnit.KG)))
        val recent = block("recent", today.minusDays(7), bench, listOf(WorkoutSet(1, 8, 65.0, WeightUnit.KG), WorkoutSet(2, 6, 70.0, WeightUnit.KG)))
        val sameDay = block("same", today, bench, listOf(WorkoutSet(1, 5, 80.0, WeightUnit.KG)))
        val otherExercise = block("other", today.minusDays(3), bench.copy(exerciseId = "other", name = "Squat"), listOf(WorkoutSet(1, 5, 120.0, WeightUnit.KG)))

        val previous = ExercisePerformanceCalculator.previousSession(listOf(older, recent, sameDay, otherExercise), bench, today)
        assertEquals("recent", previous?.id)
        assertEquals(listOf(8 to 65.0, 6 to 70.0), previous?.sets.orEmpty().map { (it.reps ?: 0) to (it.weight ?: 0.0) })
        assertEquals(70.0, ExercisePerformanceCalculator.summarize(requireNotNull(previous)).maxLoadKg ?: -1.0, 1e-9)
    }

    @Test
    fun volumePersonalRecordsAndEstimatedOneRepMaxFollowTheRules() {
        val day1 = block("d1", today.minusDays(7), bench, listOf(WorkoutSet(1, 5, 100.0, WeightUnit.KG)))
        val day2 = block("d2", today.minusDays(1), bench, listOf(WorkoutSet(1, 10, 80.0, WeightUnit.KG)))

        val records = ProgressiveOverload.personalRecords(listOf(day1, day2), bench, before = today)
        assertEquals(2, records.sessions)
        assertEquals(100.0, records.maxLoadKg ?: -1.0, 1e-9)
        assertEquals(800.0, records.bestVolumeKg ?: -1.0, 1e-9) // 10 × 80 kg
        assertEquals(100.0 * (1 + 5 / 30.0), records.bestE1rmKg ?: -1.0, 1e-9) // Epley on the 5-rep set

        val comparison = ProgressiveOverload.compare(day2, day1)
        assertEquals(-20.0, comparison.maxLoadDeltaKg ?: 0.0, 1e-9)
        assertEquals(300.0, comparison.volumeDeltaKg ?: 0.0, 1e-9)

        // Epley is not applied above 10 repetitions, and never to assisted or cardio blocks.
        assertNull(EstimatedOneRepMax.epley(100.0, 12))
        val assisted = day1.copy(exercise = bench.copy(category = ExerciseCategory.ASSISTED))
        assertNull(ProgressiveOverload.sessionE1rm(assisted))
    }
}
