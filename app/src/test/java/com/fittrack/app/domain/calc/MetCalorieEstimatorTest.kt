package com.fittrack.app.domain.calc

import com.fittrack.app.domain.required

import com.fittrack.app.domain.DomainFixtures
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.DurationSource
import com.fittrack.app.domain.model.workout.ExerciseCategory
import com.fittrack.app.domain.model.workout.Intensity
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.model.workout.WorkoutSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MetCalorieEstimatorTest {

    private val estimator = MetCalorieEstimator()

    private fun sets(count: Int, reps: Int, kg: Double? = 60.0): List<WorkoutSet> =
        (1..count).map { WorkoutSet(it, reps, kg, WeightUnit.KG) }

    private fun failure(result: CalcResult<*>): IssueCode =
        (result as? CalcResult.Failure)?.issues?.single()?.code ?: throw AssertionError("expected failure, got $result")

    @Test
    fun grossAndNetMatchTheApprovedFormula() {
        // DECISIONS C-01: gross = MET × 3.5 × kg / 200 × minutes. MET 5.0, 78 kg, 45 min → 307.125 gross; net = (5 − 1) × 3.5 × 78 / 200 × 45 = 245.7.
        assertEquals(307.125, MetCalorieEstimator.grossKcal(5.0, 78.0, 45.0), 1e-9)
        assertEquals(245.7, MetCalorieEstimator.netKcal(5.0, 78.0, 45.0), 1e-9)
    }

    @Test
    fun netIsNeverNegative() {
        assertEquals(0.0, MetCalorieEstimator.netKcal(0.5, 80.0, 60.0), 0.0)
    }

    @Test
    fun measuredDurationProducesEstimateWithInputsAndSource() {
        val result = estimator.estimate(
            EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.VIGOROUS, bodyWeightKg = 78.0, mode = CalorieMode.GROSS, measuredMinutes = 45.0),
        ).getOrNull().required()
        assertEquals(6.0, result.met, 0.0)
        assertEquals(78.0, result.weightKg, 0.0)
        assertEquals(0.75, result.durationHours, 1e-9)
        assertEquals(DurationSource.MEASURED, result.durationSource)
        assertEquals(6.0 * 3.5 * 78.0 / 200.0 * 45.0, result.grossKcal, 1e-9)
        assertEquals(5.0 * 3.5 * 78.0 / 200.0 * 45.0, result.netKcal, 1e-9)
        assertEquals(result.grossKcal, result.kcal, 0.0)
        assertTrue(result.formula.contains("MET"))
        assertTrue(result.metTableVersion.isNotBlank())
    }

    @Test
    fun modeSelectsWhichFigureIsReportedAsKcal() {
        val net = estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 78.0, CalorieMode.NET, measuredMinutes = 60.0)).getOrNull().required()
        assertEquals(net.netKcal, net.kcal, 0.0)
    }

    @Test
    fun estimatedDurationFromSetsRepsAndRest() {
        // 3 sets × 10 reps × 3 s = 90 s work; 2 rests × 90 s = 180 s; total 270 s = 4.5 min. No rest after final set.
        val minutes = estimator.estimatedDurationMinutes(ExerciseCategory.WEIGHTED, sets(3, 10), restSec = 90).getOrNull().required()
        assertEquals(4.5, minutes, 1e-9)
    }

    @Test
    fun singleSetHasNoRest() {
        assertEquals(0.5, estimator.estimatedDurationMinutes(ExerciseCategory.WEIGHTED, sets(1, 10), restSec = 90).getOrNull().required(), 1e-9)
    }

    @Test
    fun transitionTimeIsAddedOnlyWhenGiven() {
        val minutes = estimator.estimatedDurationMinutes(ExerciseCategory.BODYWEIGHT, sets(1, 10, kg = null), restSec = null, transitionSec = 60).getOrNull().required()
        assertEquals(1.5, minutes, 1e-9)
    }

    @Test
    fun estimatedAndMeasuredSourcesAreDistinguished() {
        val estimated = estimator.estimate(
            EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 78.0, CalorieMode.NET, sets = sets(3, 10), restSec = 90),
        ).getOrNull().required()
        assertEquals(DurationSource.ESTIMATED, estimated.durationSource)
        assertEquals(4.5 / 60.0, estimated.durationHours, 1e-9)
        assertEquals(3.5 * 3.5 * 78.0 / 200.0 * 4.5, estimated.grossKcal, 1e-9)
    }

    @Test
    fun missingRepetitionsReturnInsufficientInformation() {
        val withoutReps = listOf(WorkoutSet(1, reps = null, weight = 60.0, weightUnit = WeightUnit.KG))
        val r = estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 78.0, CalorieMode.NET, sets = withoutReps))
        assertEquals(IssueCode.INSUFFICIENT_WORKOUT_INFO, failure(r))
    }

    @Test
    fun multipleSetsWithoutRestAreNotGuessed() {
        val r = estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 78.0, CalorieMode.NET, sets = sets(3, 10), restSec = null))
        assertEquals(IssueCode.INSUFFICIENT_WORKOUT_INFO, failure(r))
    }

    @Test
    fun noSetsAndCardioWithoutMeasuredDurationAreInsufficient() {
        assertEquals(IssueCode.INSUFFICIENT_WORKOUT_INFO, failure(estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 78.0, CalorieMode.NET))))
        assertEquals(IssueCode.INSUFFICIENT_WORKOUT_INFO, failure(estimator.estimate(EstimateRequest(ExerciseCategory.CARDIO, Intensity.MODERATE, 78.0, CalorieMode.NET))))
    }

    @Test
    fun missingBodyWeightIsReportedNotDefaulted() {
        val r = estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, null, CalorieMode.NET, measuredMinutes = 30.0))
        assertEquals(IssueCode.MISSING_REQUIRED_DATA, failure(r))
    }

    @Test
    fun invalidBodyWeightAndDurationAreRejected() {
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, failure(estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 0.0, CalorieMode.NET, measuredMinutes = 30.0))))
        assertEquals(IssueCode.INVALID_INPUT, failure(estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 78.0, CalorieMode.NET, measuredMinutes = -5.0))))
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, failure(estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 78.0, CalorieMode.NET, measuredMinutes = 2000.0))))
    }

    @Test
    fun loadDoesNotChangeCaloriesDirectly() {
        val light = estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 78.0, CalorieMode.GROSS, sets = sets(3, 10, kg = 20.0), restSec = 90)).getOrNull().required()
        val heavy = estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.MODERATE, 78.0, CalorieMode.GROSS, sets = sets(3, 10, kg = 140.0), restSec = 90)).getOrNull().required()
        assertEquals(light.grossKcal, heavy.grossKcal, 1e-9)
    }

    @Test
    fun bodyweightExercisesEstimateWithoutExternalLoad() {
        val result = estimator.estimate(
            EstimateRequest(ExerciseCategory.BODYWEIGHT, Intensity.MODERATE, 78.0, CalorieMode.NET, sets = sets(3, 12, kg = null), restSec = 60),
        ).getOrNull().required()
        assertEquals(3.8, result.met, 0.0)
        assertTrue(result.kcal > 0.0)
    }

    @Test
    fun restBasisAssumptionIsReportedForMeasuredResistance() {
        val result = estimator.estimate(EstimateRequest(ExerciseCategory.WEIGHTED, Intensity.LIGHT, 78.0, CalorieMode.NET, measuredMinutes = 30.0)).getOrNull().required()
        assertTrue(result.assumptions.any { it.contains("include rest periods") })
        assertTrue(result.warnings.any { it.contains("planning defaults") })
    }

    @Test
    fun everyCategoryAndIntensityHasAReference() {
        for (category in ExerciseCategory.entries) {
            for (intensity in Intensity.entries) {
                assertTrue("$category/$intensity", MetReferenceTable.V1.lookup(category, intensity) != null)
            }
        }
    }

    @Test
    fun rpeMapsToIntensityInDocumentedBands() {
        val table = mapOf(
            0 to null, 1 to Intensity.LIGHT, 4 to Intensity.LIGHT, 5 to Intensity.MODERATE,
            7 to Intensity.MODERATE, 8 to Intensity.VIGOROUS, 10 to Intensity.VIGOROUS, 11 to null,
        )
        for ((rpe, expected) in table) {
            assertEquals("rpe $rpe", expected, Intensity.fromRpe(rpe))
        }
    }

    @Test
    fun workoutFactorySavesEntryWithoutEstimateWhenWeightIsUnknown() {
        val request = WorkoutRequest(
            id = "w1", date = DomainFixtures.today, loggedAt = DomainFixtures.now, zoneId = "Asia/Kolkata",
            bodyPart = com.fittrack.app.domain.model.workout.BodyPart.CHEST, exercise = DomainFixtures.exerciseRef(),
            sets = sets(3, 10), measuredDurationMin = null, sessionDurationMin = null, restSec = 90,
            intensity = Intensity.MODERATE, rpe = null, notes = null,
        )
        val result = WorkoutEntryFactory.create(request, bodyWeightKg = null, calorieMode = CalorieMode.NET) as CalcResult.Success
        assertEquals(null, result.value.calories)
        assertTrue(result.warnings.any { it.code == IssueCode.MISSING_REQUIRED_DATA })
    }

    @Test
    fun workoutFactoryAttachesEstimateWhenInputsAreComplete() {
        val request = WorkoutRequest(
            id = "w2", date = DomainFixtures.today, loggedAt = DomainFixtures.now, zoneId = "Asia/Kolkata",
            bodyPart = com.fittrack.app.domain.model.workout.BodyPart.CHEST, exercise = DomainFixtures.exerciseRef(),
            sets = sets(3, 10), measuredDurationMin = 45.0, sessionDurationMin = 60.0, restSec = 90,
            intensity = null, rpe = 8, notes = " felt good ",
        )
        val value = (WorkoutEntryFactory.create(request, 78.0, CalorieMode.NET) as CalcResult.Success).value
        assertEquals(Intensity.VIGOROUS, value.intensity)
        assertEquals(6.0 * 3.5 * 78.0 / 200.0 * 45.0, value.calories.required().grossKcal, 1e-9)
        assertEquals("felt good", value.notes)
    }
}
