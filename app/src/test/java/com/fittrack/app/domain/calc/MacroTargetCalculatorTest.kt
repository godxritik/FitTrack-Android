package com.fittrack.app.domain.calc

import com.fittrack.app.domain.required

import com.fittrack.app.domain.common.CalcResult
import com.fittrack.app.domain.common.IssueCode
import com.fittrack.app.domain.common.getOrNull
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.MacroOverrides
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MacroTargetCalculatorTest {

    private fun calc(
        target: Double = 2200.0,
        weight: Double = 78.0,
        goal: Goal = Goal.MAINTAIN,
        overrides: MacroOverrides = MacroOverrides(),
    ) = MacroTargetCalculator.calculate(target, weight, goal, overrides)

    private fun code(result: CalcResult<*>): IssueCode =
        (result as? CalcResult.Failure)?.issues?.first()?.code ?: throw AssertionError("expected failure, got $result")

    @Test
    fun automaticTargetsForMaintenance() {
        val t = calc().getOrNull().required()
        assertEquals(1.4 * 78.0, t.proteinG, 1e-9)                 // 109.2 g
        assertEquals(2200.0 * 0.25 / 9.0, t.fatG, 1e-9)            // 61.11 g
        assertEquals((2200.0 - t.proteinG * 4 - t.fatG * 9) / 4, t.carbsG, 1e-9)
        assertEquals(14.0 * 2.2, t.fibreG, 1e-9)                   // 30.8 g
    }

    @Test
    fun macroEnergyAddsUpToTheCalorieTarget() {
        val t = calc().getOrNull().required()
        assertEquals(2200.0, t.proteinG * 4 + t.carbsG * 4 + t.fatG * 9, 1e-6)
    }

    @Test
    fun goalSpecificProteinTargets() {
        assertEquals(1.8 * 78.0, calc(goal = Goal.LOSE).getOrNull().required().proteinG, 1e-9)
        assertEquals(1.6 * 78.0, calc(goal = Goal.GAIN).getOrNull().required().proteinG, 1e-9)
    }

    @Test
    fun manualOverridesAreUsedAndLabelled() {
        val t = calc(overrides = MacroOverrides(proteinG = 150.0, fatG = 70.0)).getOrNull().required()
        assertEquals(150.0, t.proteinG, 0.0)
        assertEquals(70.0, t.fatG, 0.0)
        assertEquals(TargetSource.MANUAL, t.sources[MacroKind.PROTEIN])
        assertEquals(TargetSource.AUTO, t.sources[MacroKind.CARBOHYDRATE])
        assertEquals((2200.0 - 150.0 * 4 - 70.0 * 9) / 4, t.carbsG, 1e-9)
    }

    @Test
    fun manualCarbsAreAcceptedWhenTheBudgetFits() {
        val t = calc(overrides = MacroOverrides(carbsG = 200.0)).getOrNull().required()
        assertEquals(200.0, t.carbsG, 0.0)
    }

    @Test
    fun manualCarbsThatExceedTheBudgetAreIncompatible() {
        assertEquals(IssueCode.INCOMPATIBLE_TARGET, code(calc(overrides = MacroOverrides(carbsG = 400.0))))
    }

    @Test
    fun proteinAndFatAboveTheCalorieBudgetAreIncompatible() {
        // 1.8 g/kg × 100 kg = 180 g protein = 720 kcal; 25 % of 800 kcal as fat ≈ 200 kcal; total 920 > 800.
        assertEquals(IssueCode.INCOMPATIBLE_TARGET, code(calc(target = 800.0, weight = 100.0, goal = Goal.LOSE)))
    }

    @Test
    fun carbohydrateNeverBecomesNegative() {
        // Protein and fat fit, but a manual protein value leaves no room for carbs.
        val result = calc(target = 1000.0, overrides = MacroOverrides(proteinG = 240.0, fatG = 30.0))
        assertTrue(result is CalcResult.Failure)
    }

    @Test
    fun fibreOverrideAndDefaultAreBothSupported() {
        assertEquals(42.0, calc(target = 3000.0, overrides = MacroOverrides(fibreG = 42.0)).getOrNull().required().fibreG, 0.0)
        assertEquals(14.0, calc(target = 1000.0).getOrNull().required().fibreG, 1e-9)
    }

    @Test
    fun invalidInputsAreRejected() {
        assertEquals(IssueCode.INVALID_INPUT, code(calc(target = 0.0)))
        assertEquals(IssueCode.INVALID_INPUT, code(calc(weight = Double.NaN)))
        assertEquals(IssueCode.INVALID_INPUT, code(calc(overrides = MacroOverrides(fatG = -1.0))))
    }

    @Test
    fun policyDefaultsAreConfigurable() {
        val policy = MacroPolicy(fatPercentOfCalories = 30.0)
        val t = MacroTargetCalculator.calculate(2000.0, 70.0, Goal.MAINTAIN, MacroOverrides(), policy).getOrNull().required()
        assertEquals(2000.0 * 0.30 / 9.0, t.fatG, 1e-9)
    }
}
