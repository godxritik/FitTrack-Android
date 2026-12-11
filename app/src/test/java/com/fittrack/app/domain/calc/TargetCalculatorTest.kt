package com.fittrack.app.domain.calc

import com.fittrack.app.domain.required

import com.fittrack.app.domain.DomainFixtures
import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.profile.ActivityLevel
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetCalculatorTest {

    private val calc = TargetCalculator(DomainFixtures.clock)

    private fun issueCode(result: CalcResult<*>): IssueCode =
        (result as? CalcResult.Failure)?.issues?.first()?.code ?: throw AssertionError("expected failure, got $result")

    @Test
    fun mifflinStJeorMaleAndFemaleEquations() {
        // Male: 10·78 + 6.25·178 − 5·30 + 5 = 1747.5
        assertEquals(1747.5, TargetCalculator.mifflinStJeor(Sex.MALE, 30, 178.0, 78.0), 1e-9)
        // Female: 10·60 + 6.25·165 − 5·30 − 161 = 1320.25
        assertEquals(1320.25, TargetCalculator.mifflinStJeor(Sex.FEMALE, 30, 165.0, 60.0), 1e-9)
    }

    @Test
    fun everyActivityMultiplierIsApplied() {
        val expected = mapOf(
            ActivityLevel.SEDENTARY to 1.2, ActivityLevel.LIGHT to 1.375, ActivityLevel.MODERATE to 1.55,
            ActivityLevel.ACTIVE to 1.725, ActivityLevel.VERY_ACTIVE to 1.9,
        )
        for ((level, multiplier) in expected) {
            val result = calc.automatic(DomainFixtures.profile(activity = level, goal = Goal.MAINTAIN)).getOrNull().required()
            assertEquals(level.name, multiplier, level.multiplier, 0.0)
            assertEquals(level.name, 1747.5 * multiplier, result.tdeeKcal.required(), 1e-9)
            assertEquals(result.tdeeKcal.required(), result.calorieTarget, 1e-9)
        }
    }

    @Test
    fun goalAdjustmentsAreSeparateAndConfigurable() {
        val lose = calc.automatic(DomainFixtures.profile(goal = Goal.LOSE)).getOrNull().required()
        val gain = calc.automatic(DomainFixtures.profile(goal = Goal.GAIN)).getOrNull().required()
        val maintain = calc.automatic(DomainFixtures.profile(goal = Goal.MAINTAIN)).getOrNull().required()
        assertEquals(-400.0, lose.goalAdjustmentKcal.required(), 0.0)
        assertEquals(300.0, gain.goalAdjustmentKcal.required(), 0.0)
        assertEquals(0.0, maintain.goalAdjustmentKcal.required(), 0.0)
        assertEquals(lose.tdeeKcal.required() - 400.0, lose.calorieTarget, 1e-9)

        val custom = TargetCalculator(DomainFixtures.clock, TargetPolicy(deficitKcal = 500.0))
        assertEquals(-500.0, custom.automatic(DomainFixtures.profile(goal = Goal.LOSE)).getOrNull().required().goalAdjustmentKcal.required(), 0.0)
    }

    @Test
    fun resultReturnsBmrTdeeAndTargetSeparatelyWithExplanation() {
        val result = calc.automatic(DomainFixtures.profile()).getOrNull().required()
        assertEquals(1747.5, result.bmrKcal.required(), 1e-9)
        assertEquals(1747.5 * 1.55, result.tdeeKcal.required(), 1e-9)
        assertEquals(TargetSource.AUTO, result.source)
        assertTrue(result.explanation.any { it.contains("estimated, not measured") })
        assertTrue(result.explanation.any { it.contains("already includes habitual exercise") })
    }

    @Test
    fun manualOverrideReplacesTargetAndKeepsReferenceValues() {
        val result = calc.resolve(DomainFixtures.profile(calorieMode = TargetMode.MANUAL, manualCalorieTarget = 2000.0)).getOrNull().required()
        assertEquals(2000.0, result.calorieTarget, 0.0)
        assertEquals(TargetSource.MANUAL, result.source)
        assertNull(result.goalAdjustmentKcal)
        assertEquals(1747.5, result.bmrKcal.required(), 1e-9)
    }

    @Test
    fun manualModeWithoutValueIsMissingDataNotDefaulted() {
        val result = calc.resolve(DomainFixtures.profile(calorieMode = TargetMode.MANUAL, manualCalorieTarget = null))
        assertEquals(IssueCode.MISSING_REQUIRED_DATA, issueCode(result))
    }

    @Test
    fun manualTargetOutsideRangeIsRejected() {
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, issueCode(calc.manual(DomainFixtures.profile(calorieMode = TargetMode.MANUAL, manualCalorieTarget = 100.0))))
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, issueCode(calc.manual(DomainFixtures.profile(calorieMode = TargetMode.MANUAL, manualCalorieTarget = 20000.0))))
        assertEquals(IssueCode.INVALID_INPUT, issueCode(calc.manual(DomainFixtures.profile(calorieMode = TargetMode.MANUAL, manualCalorieTarget = Double.NaN))))
    }

    @Test
    fun manualTargetWorksForProfilesWithoutAnAutomaticEquation() {
        val result = calc.resolve(DomainFixtures.profile(sex = Sex.OTHER, calorieMode = TargetMode.MANUAL, manualCalorieTarget = 2100.0)).getOrNull().required()
        assertEquals(2100.0, result.calorieTarget, 0.0)
        assertNull(result.bmrKcal)
    }

    @Test
    fun automaticCalculationRefusesSexWithoutEquation() {
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, issueCode(calc.automatic(DomainFixtures.profile(sex = Sex.OTHER))))
    }

    @Test
    fun automaticCalculationIsLimitedToAdults() {
        val now = DomainFixtures.today
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, issueCode(calc.automatic(DomainFixtures.profile(birthDate = now.minusYears(17)))))
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, issueCode(calc.automatic(DomainFixtures.profile(birthDate = now.minusYears(81)))))
        assertTrue(calc.automatic(DomainFixtures.profile(birthDate = now.minusYears(18))).getOrNull() != null)
        assertTrue(calc.automatic(DomainFixtures.profile(birthDate = now.minusYears(80))).getOrNull() != null)
    }

    @Test
    fun futureBirthDateIsRejected() {
        assertEquals(IssueCode.INVALID_INPUT, issueCode(calc.automatic(DomainFixtures.profile(birthDate = LocalDate.of(2030, 1, 1)))))
    }

    @Test
    fun invalidHeightAndWeightAreRejected() {
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, issueCode(calc.automatic(DomainFixtures.profile(heightCm = 90.0))))
        assertEquals(IssueCode.INVALID_INPUT, issueCode(calc.automatic(DomainFixtures.profile(weightKg = Double.NaN))))
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, issueCode(calc.automatic(DomainFixtures.profile(weightKg = 500.0))))
    }

    @Test
    fun ageIsWholeYearsAtTheGivenDate() {
        val birth = LocalDate.of(1996, 12, 11)
        assertEquals(29, TargetCalculator.ageYears(birth, LocalDate.of(2026, 12, 10)))
        assertEquals(30, TargetCalculator.ageYears(birth, LocalDate.of(2026, 12, 11)))
        assertNull(TargetCalculator.ageYears(birth, LocalDate.of(1990, 1, 1)))
    }

    @Test
    fun restrictiveTargetsAreFlaggedForReviewNotRejected() {
        // Female, sedentary, 1320 BMR × 1.2 = 1584 TDEE; lose 400 → 1184 kcal, below the 1200 review floor.
        val result = calc.automatic(DomainFixtures.profile(sex = Sex.FEMALE, heightCm = 165.0, weightKg = 60.0, activity = ActivityLevel.SEDENTARY, goal = Goal.LOSE)) as CalcResult.Success
        assertEquals(1184.3, result.value.calorieTarget, 1e-9)
        assertEquals(IssueCode.SUSPICIOUS_DATA, result.warnings.single().code)
    }

    @Test
    fun noReviewWarningAboveFloor() {
        val result = calc.automatic(DomainFixtures.profile()) as CalcResult.Success
        assertTrue(result.warnings.isEmpty())
    }

    @Test
    fun targetPolicyAgeRangeIsConfigurable() {
        val strict = TargetCalculator(DomainFixtures.clock, TargetPolicy(adultAgeRange = 25..60))
        assertEquals(IssueCode.OUT_OF_SUPPORTED_RANGE, issueCode(strict.automatic(DomainFixtures.profile(birthDate = DomainFixtures.today.minusYears(20)))))
    }
}
