package com.fittrack.app.domain

import com.fittrack.app.domain.calc.AutoUnavailableReason
import com.fittrack.app.domain.calc.ProfileTargetsCalculator
import com.fittrack.app.domain.calc.TargetCalculator
import com.fittrack.app.domain.calc.TargetSource
import com.fittrack.app.domain.calc.WeightSource
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.progress.WeightLog
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.units.BodyMeasurements
import com.fittrack.app.domain.validation.WeightValidator
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileTargetsTest {

    private val calc = ProfileTargetsCalculator(TargetCalculator(DomainFixtures.clock))
    private val today = DomainFixtures.today

    @Test
    fun effectiveWeightIsLatestMeasurementNotTheStoredStartingWeight() {
        val log = WeightLog(listOf(DomainFixtures.weight(today.minusDays(10), 80.0), DomainFixtures.weight(today.minusDays(1), 77.0)))
        val w = calc.effectiveWeight(DomainFixtures.profile(weightKg = 82.0), log)
        assertEquals(77.0, w.kg, 0.0)
        assertEquals(WeightSource.HISTORY, w.source)
        assertEquals(today.minusDays(1), w.measuredOn)
    }

    @Test
    fun olderMeasurementAddedLaterDoesNotReplaceNewerOne() {
        val log = WeightLog(listOf(DomainFixtures.weight(today, 77.0), DomainFixtures.weight(today.minusDays(30), 90.0)))
        assertEquals(77.0, calc.effectiveWeight(DomainFixtures.profile(), log).kg, 0.0)
    }

    @Test
    fun emptyOrMissingHistoryFallsBackToProfileBaseline() {
        val p = DomainFixtures.profile(weightKg = 82.0)
        assertEquals(WeightSource.PROFILE_BASELINE, calc.effectiveWeight(p, null).source)
        assertEquals(82.0, calc.effectiveWeight(p, WeightLog()).kg, 0.0)
    }

    @Test
    fun automaticTargetUsesEffectiveWeight() {
        val log = WeightLog(listOf(DomainFixtures.weight(today, 70.0)))
        val summary = calc.summarize(DomainFixtures.profile(weightKg = 78.0), log)
        // 10·70 + 6.25·178 − 5·30 + 5 = 1667.5
        assertEquals(1667.5, summary.automatic?.bmrKcal ?: 0.0, 1e-9)
        assertEquals(summary.automatic, summary.active)
    }

    @Test
    fun manualTargetIsIndependentOfWeightButAutomaticReferenceStillShown() {
        val p = DomainFixtures.profile(calorieMode = TargetMode.MANUAL, manualCalorieTarget = 2100.0)
        val heavy = calc.summarize(p, WeightLog(listOf(DomainFixtures.weight(today, 95.0))))
        val light = calc.summarize(p, WeightLog(listOf(DomainFixtures.weight(today, 65.0))))
        assertEquals(2100.0, heavy.active?.calorieTarget ?: 0.0, 0.0)
        assertEquals(2100.0, light.active?.calorieTarget ?: 0.0, 0.0)
        assertEquals(TargetSource.MANUAL, heavy.active?.source)
        assertTrue((heavy.automatic?.bmrKcal ?: 0.0) > (light.automatic?.bmrKcal ?: 0.0))
    }

    @Test
    fun sexOtherHasNoAutomaticValuesAndNoFabricatedBmr() {
        val p = DomainFixtures.profile(sex = Sex.OTHER, calorieMode = TargetMode.MANUAL, manualCalorieTarget = 2000.0)
        val s = calc.summarize(p, null)
        assertNull(s.automatic)
        assertEquals(AutoUnavailableReason.NO_APPLICABLE_EQUATION, s.automaticUnavailable)
        assertNull(s.active?.bmrKcal)
        assertEquals(2000.0, s.active?.calorieTarget ?: 0.0, 0.0)
        assertTrue(s.macros is CalcResult.Success)
    }

    @Test
    fun earlyUnavailabilityUsesThePolicyAgeRange() {
        assertEquals(AutoUnavailableReason.NO_APPLICABLE_EQUATION, calc.earlyUnavailability(Sex.OTHER, null, today))
        assertEquals(AutoUnavailableReason.AGE_OUTSIDE_RANGE, calc.earlyUnavailability(Sex.FEMALE, today.minusYears(17), today))
        assertNull(calc.earlyUnavailability(Sex.FEMALE, today.minusYears(18), today))
        assertNull(calc.earlyUnavailability(null, null, today))
    }

    @Test
    fun customGoalAdjustmentReplacesPolicyDefaultWithinRange() {
        val base = DomainFixtures.profile(goal = Goal.LOSE)
        val default = calc.summarize(base, null).automatic
        val custom = calc.summarize(base.copy(goalAdjustmentKcal = 550.0), null).automatic
        assertEquals(-400.0, default?.goalAdjustmentKcal ?: 0.0, 0.0)
        assertEquals(-550.0, custom?.goalAdjustmentKcal ?: 0.0, 0.0)
        assertEquals((default?.tdeeKcal ?: 0.0) - 550.0, custom?.calorieTarget ?: 0.0, 1e-9)
        val gain = calc.summarize(DomainFixtures.profile(goal = Goal.GAIN).copy(goalAdjustmentKcal = 250.0), null).automatic
        assertEquals(250.0, gain?.goalAdjustmentKcal ?: 0.0, 0.0)
    }

    @Test
    fun goalAdjustmentOutsideRangeIsRejectedAndIgnoredForMaintenance() {
        val tooBig = calc.summarize(DomainFixtures.profile(goal = Goal.LOSE).copy(goalAdjustmentKcal = 1500.0), null)
        assertNull(tooBig.active)
        assertEquals("goalAdjustmentKcal", tooBig.activeIssues.single().field)
        val maintain = calc.summarize(DomainFixtures.profile(goal = Goal.MAINTAIN).copy(goalAdjustmentKcal = 600.0), null)
        assertEquals(0.0, maintain.automatic?.goalAdjustmentKcal ?: -1.0, 0.0)
    }

    @Test
    fun reviewWarningSurfacesInSummary() {
        val p = DomainFixtures.profile(calorieMode = TargetMode.MANUAL, manualCalorieTarget = 1000.0)
        assertTrue(calc.summarize(p, null).activeWarnings.any { it.code == IssueCode.SUSPICIOUS_DATA })
    }

    @Test
    fun exerciseAddBackIsEffectiveOnlyForManualTargetDeclaredToExcludeExercise() {
        val auto = DomainFixtures.profile().copy(remainingIncludesExercise = true)
        assertFalse(auto.exerciseAddBackEffective)
        val manualUndeclared = DomainFixtures.profile(calorieMode = TargetMode.MANUAL, manualCalorieTarget = 2000.0).copy(remainingIncludesExercise = true)
        assertFalse(manualUndeclared.exerciseAddBackEffective)
        val declared = manualUndeclared.copy(manualTargetExcludesExercise = true)
        assertTrue(declared.exerciseAddBackEffective)
        assertFalse(declared.copy(remainingIncludesExercise = false).exerciseAddBackEffective)
    }

    @Test
    fun weightLogOrderingIsNewestFirstAndDeterministic() {
        val a = DomainFixtures.weight(today.minusDays(2), 79.0, id = "a")
        val b = DomainFixtures.weight(today, 78.0, id = "b")
        val c = DomainFixtures.weight(today.minusDays(5), 80.0, id = "c")
        val log = WeightLog(listOf(a, b, c))
        assertEquals(listOf("b", "a", "c"), log.newestFirst().map { it.id })
        assertEquals("b", log.latest()?.id)
        assertEquals("c", log.earliest()?.id)
    }

    @Test
    fun weightValidatorRejectsFutureDatesAndDuplicateIds() {
        assertTrue(WeightValidator.validate(DomainFixtures.weight(today.plusDays(1), 78.0), today) is CalcResult.Failure)
        assertTrue(WeightValidator.validate(DomainFixtures.weight(today, 78.0), today) is CalcResult.Success)
        val dupeIds = listOf(DomainFixtures.weight(today, 78.0, id = "x"), DomainFixtures.weight(today.minusDays(1), 78.0, id = "x"))
        assertTrue(WeightValidator.validateSeries(dupeIds) is CalcResult.Failure)
    }

    @Test
    fun bodyMeasurementConversions() {
        assertEquals(177.8, BodyMeasurements.feetInchesToCm(5.0, 10.0), 1e-9)
        assertEquals(152.4, BodyMeasurements.feetInchesToCm(5.0, 0.0), 1e-9)
        val fi = BodyMeasurements.cmToFeetInches(177.8)
        assertEquals(5, fi.feet)
        assertEquals(10.0, fi.inches, 0.0)
        // 182.8 cm = 71.97 in → rounds to 72 in → carried to 6 ft 0 in, never "5 ft 12 in"
        val carried = BodyMeasurements.cmToFeetInches(182.8)
        assertEquals(6, carried.feet)
        assertEquals(0.0, carried.inches, 0.0)
        assertEquals(80.0, BodyMeasurements.toKg(176.36980974790507, WeightUnit.LB), 1e-9)
        assertEquals(176.3698097479, BodyMeasurements.fromKg(80.0, WeightUnit.LB), 1e-9)
        assertEquals(72.5, BodyMeasurements.toKg(72.5, WeightUnit.KG), 0.0)
    }

    @Test
    fun conversionRoundTripKeepsFullPrecision() {
        val kg = 81.234567
        assertEquals(kg, BodyMeasurements.toKg(BodyMeasurements.fromKg(kg, WeightUnit.LB), WeightUnit.LB), 1e-12)
        val createdAt = Instant.parse("2026-12-11T00:00:00Z")
        assertEquals(LocalDate.of(2026, 12, 11), createdAt.atZone(java.time.ZoneOffset.UTC).toLocalDate())
    }
}
