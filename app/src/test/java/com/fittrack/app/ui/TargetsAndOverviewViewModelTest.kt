@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.fittrack.app.ui

import com.fittrack.app.domain.calc.TargetSource
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.repository.DocumentKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.testing.MainDispatcherRule
import com.fittrack.app.testing.TestGraph
import com.fittrack.app.ui.common.FieldError
import com.fittrack.app.ui.profile.ProfileOverviewUiState
import com.fittrack.app.ui.profile.ProfileOverviewViewModel
import com.fittrack.app.ui.targets.TargetField
import com.fittrack.app.ui.targets.TargetsViewModel
import java.time.Duration
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TargetsAndOverviewViewModelTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @get:Rule
    val main = MainDispatcherRule()

    // 80 kg, 178 cm, 30 y, male: BMR = 800 + 1112.5 − 150 + 5 = 1767.5; × 1.55 = 2739.625 TDEE
    private val bmr80 = 1767.5
    private val tdee80 = 1767.5 * 1.55

    private suspend fun graphWithProfile(goal: Goal = Goal.MAINTAIN, sex: Sex = Sex.MALE, mode: TargetMode = TargetMode.AUTO, manual: Double? = null): TestGraph {
        val g = TestGraph(tmp.root)
        g.createProfile(g.profile(goal = goal, sex = sex, mode = mode, manual = manual))
        return g
    }

    private fun targets(g: TestGraph) = TargetsViewModel(g.profiles, g.weights, g.profileTargets, g.targetCalculator.policy, g.clock)
    private fun overview(g: TestGraph) = ProfileOverviewViewModel(g.profiles, g.weights, g.settings, g.notices, g.profileTargets, g.clock)

    private suspend fun addWeight(g: TestGraph, kg: Double) {
        g.clock.advance(Duration.ofDays(1))
        g.weights.add(WeightEntry("w-$kg", g.clock.today, kg, g.clock.instant(), g.clock.instant()))
    }

    // ---------------- targets ----------------

    @Test
    fun automaticPreviewComesFromTheCalculator() = runTest {
        val s = targets(graphWithProfile()).state.value
        assertFalse(s.loading)
        assertEquals(bmr80, s.automatic?.bmrKcal ?: 0.0, 1e-9)
        assertEquals(tdee80, s.active?.calorieTarget ?: 0.0, 1e-9)
        assertEquals(1.55, s.activityMultiplier ?: 0.0, 0.0)
        assertFalse(s.canSave) // nothing changed yet
    }

    @Test
    fun customDeficitWithinRangeAndRejectedOutsideRange() = runTest {
        val g = graphWithProfile(goal = Goal.LOSE)
        val vm = targets(g)
        assertEquals(400.0, vm.state.value.defaultAdjustmentKcal ?: 0.0, 0.0)
        vm.onAdjustment("550")
        assertEquals(tdee80 - 550.0, vm.state.value.active?.calorieTarget ?: 0.0, 1e-9)
        assertTrue(vm.state.value.canSave)
        vm.onAdjustment("1500")
        assertEquals(FieldError.OUT_OF_RANGE, vm.state.value.errors[TargetField.ADJUSTMENT])
        assertFalse(vm.state.value.canSave)
        vm.onAdjustment("550")
        vm.save()
        assertEquals(550.0, (g.profiles.get() as DocumentState.Available).value.goalAdjustmentKcal ?: 0.0, 0.0)
    }

    @Test
    fun manualTargetSavesAndSurvivesSwitchingBackToAutomatic() = runTest {
        val g = graphWithProfile()
        val vm = targets(g)
        vm.onMode(TargetMode.MANUAL)
        assertEquals(FieldError.REQUIRED, vm.state.value.errors[TargetField.MANUAL_TARGET])
        vm.onManualTarget("2100")
        assertEquals(TargetSource.MANUAL, vm.state.value.active?.source)
        assertEquals(2100.0, vm.state.value.active?.calorieTarget ?: 0.0, 0.0)
        vm.save()
        vm.onMode(TargetMode.AUTO)
        vm.save()
        val stored = (g.profiles.get() as DocumentState.Available).value
        assertEquals(TargetMode.AUTO, stored.calorieMode)
        assertEquals(2100.0, stored.manualCalorieTarget ?: 0.0, 0.0)
    }

    @Test
    fun lowManualTargetIsFlaggedForReviewButAllowed() = runTest {
        val vm = targets(graphWithProfile())
        vm.onMode(TargetMode.MANUAL)
        vm.onManualTarget("1100")
        assertTrue(vm.state.value.targetNeedsReview)
        assertTrue(vm.state.value.canSave)
    }

    @Test
    fun macroOverridesRecalculateCarbsAndIncompatibleAllocationsAreBlocked() = runTest {
        val vm = targets(graphWithProfile())
        val autoCarbs = vm.state.value.macros?.carbsG ?: 0.0
        vm.onProtein("150")
        val macros = vm.state.value.macros
        assertEquals(150.0, macros?.proteinG ?: 0.0, 0.0)
        assertTrue((macros?.carbsG ?: 0.0) < autoCarbs)
        val energy = vm.state.value.macroEnergy
        assertEquals(tdee80, energy?.totalKcal ?: 0.0, 1e-6) // carbs fill the remainder; fibre excluded
        vm.onProtein("700")
        assertEquals(FieldError.MACROS_EXCEED_TARGET, vm.state.value.errors[TargetField.PROTEIN])
        assertNull(vm.state.value.macros)
        assertFalse(vm.state.value.canSave)
        vm.resetMacros()
        assertEquals(autoCarbs, vm.state.value.macros?.carbsG ?: 0.0, 1e-9)
    }

    @Test
    fun exerciseAddBackOnlyForManualTargetThatExcludesExercise() = runTest {
        val g = graphWithProfile()
        val vm = targets(g)
        assertFalse(vm.state.value.addBackEligible)
        vm.onMode(TargetMode.MANUAL)
        vm.onManualTarget("2000")
        assertFalse(vm.state.value.addBackEligible)
        vm.onExcludesExercise(true)
        assertTrue(vm.state.value.addBackEligible)
        vm.onAddBack(true)
        vm.save()
        val stored = (g.profiles.get() as DocumentState.Available).value
        assertTrue(stored.exerciseAddBackEffective)
        // Switching to automatic makes it ineffective even though the preference is kept.
        assertFalse(stored.copy(calorieMode = TargetMode.AUTO).exerciseAddBackEffective)
    }

    @Test
    fun newWeightRecalculatesAutomaticPreviewAndKeepsManualTarget() = runTest {
        val g = graphWithProfile()
        val vm = targets(g)
        addWeight(g, 70.0)
        assertEquals(bmr80 - 100.0, vm.state.value.automatic?.bmrKcal ?: 0.0, 1e-9)

        val m = TestGraph(tmp.newFolder())
        m.createProfile(m.profile(mode = TargetMode.MANUAL, manual = 2300.0))
        val manualVm = targets(m)
        addWeight(m, 60.0)
        assertEquals(2300.0, manualVm.state.value.active?.calorieTarget ?: 0.0, 0.0)
    }

    @Test
    fun duplicateSaveWritesOnce() = runTest {
        val g = graphWithProfile()
        val vm = targets(g)
        vm.onMode(TargetMode.MANUAL)
        vm.onManualTarget("2000")
        vm.save()
        val first = (g.profiles.get() as DocumentState.Available).value.updatedAt
        g.clock.advance(Duration.ofMinutes(1))
        vm.save() // nothing changed since the last save: canSave is false
        assertEquals(first, (g.profiles.get() as DocumentState.Available).value.updatedAt)
    }

    // ---------------- overview ----------------

    @Test
    fun overviewShowsEstimatesFromLatestWeight() = runTest {
        val g = graphWithProfile()
        val vm = overview(g)
        val ready = vm.state.value as ProfileOverviewUiState.Ready
        assertEquals(30, ready.overview.ageYears)
        assertEquals(80.0, ready.overview.effectiveWeight.kg, 0.0)
        assertEquals(bmr80, ready.overview.automatic?.bmrKcal ?: 0.0, 1e-9)
        addWeight(g, 75.0)
        val after = vm.state.value as ProfileOverviewUiState.Ready
        assertEquals(75.0, after.overview.effectiveWeight.kg, 0.0)
        assertEquals(bmr80 - 50.0, after.overview.automatic?.bmrKcal ?: 0.0, 1e-9)
        assertEquals(after.overview.automatic?.calorieTarget, after.overview.active?.calorieTarget)
    }

    @Test
    fun overviewForSexOtherShowsNoFabricatedEstimates() = runTest {
        val g = graphWithProfile(sex = Sex.OTHER, mode = TargetMode.MANUAL, manual = 2000.0)
        val ready = overview(g).state.value as ProfileOverviewUiState.Ready
        assertNull(ready.overview.automatic)
        assertEquals(2000.0, ready.overview.active?.calorieTarget ?: 0.0, 0.0)
        assertTrue(ready.overview.macros != null)
    }

    @Test
    fun overviewReportsMissingAndRecoveryNotices() = runTest {
        assertEquals(ProfileOverviewUiState.Missing, overview(TestGraph(tmp.newFolder())).state.value)

        val g = graphWithProfile()
        g.profiles.update { it.copy(name = "Second") }
        g.file("profile.json").writeText("{ damaged")
        val restarted = g.restarted()
        val ready = overview(restarted).state.value as ProfileOverviewUiState.Ready
        assertEquals("Ravi", ready.overview.profile.name)
        assertEquals(DocumentKind.PROFILE, ready.notices.single().document)
    }
}
