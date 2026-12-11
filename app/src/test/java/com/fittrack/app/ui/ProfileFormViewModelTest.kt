@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.fittrack.app.ui

import com.fittrack.app.data.storage.FaultyFileOps
import com.fittrack.app.domain.calc.AutoUnavailableReason
import com.fittrack.app.domain.model.profile.ActivityLevel
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.units.HeightUnit
import com.fittrack.app.testing.MainDispatcherRule
import com.fittrack.app.testing.TestGraph
import com.fittrack.app.ui.common.FieldError
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.profile.ProfileField
import com.fittrack.app.ui.profile.ProfileFormMode
import com.fittrack.app.ui.profile.ProfileFormViewModel
import java.time.Duration
import java.time.LocalDate
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProfileFormViewModelTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @get:Rule
    val main = MainDispatcherRule()

    private fun vm(g: TestGraph, mode: ProfileFormMode = ProfileFormMode.SETUP) =
        ProfileFormViewModel(mode, g.profiles, g.settings, g.createProfile, g.profileTargets, g.clock, g.ids)

    private fun ProfileFormViewModel.fillValid() {
        onName("  Ravi  ")
        onBirthDate(LocalDate.of(1996, 12, 11))
        onSex(Sex.MALE)
        onHeightCm("178")
        onWeight("80")
        onActivity(ActivityLevel.MODERATE)
        onGoal(Goal.LOSE)
    }

    @Test
    fun initialSetupStateRequiresEverythingAndAssignsNothing() = runTest {
        val s = vm(TestGraph(tmp.root)).state.value
        assertFalse(s.loading)
        assertFalse(s.canSave)
        assertNull(s.sex)
        assertNull(s.activity)
        assertNull(s.goal)
        assertNull(s.birthDate)
        assertEquals("", s.weight)
        assertEquals(
            listOf(ProfileField.BIRTH_DATE, ProfileField.SEX, ProfileField.HEIGHT, ProfileField.WEIGHT, ProfileField.ACTIVITY, ProfileField.GOAL),
            s.missing,
        )
    }

    @Test
    fun unitsComeFromSettings() = runTest {
        val g = TestGraph(tmp.root)
        g.settings.update { it.copy(weightUnit = WeightUnit.LB, heightUnit = HeightUnit.FT_IN) }
        val s = vm(g).state.value
        assertEquals(WeightUnit.LB, s.weightUnit)
        assertEquals(HeightUnit.FT_IN, s.heightUnit)
    }

    @Test
    fun validFormSavesProfileAndInitialWeight() = runTest {
        val g = TestGraph(tmp.root)
        val vm = vm(g)
        vm.fillValid()
        assertTrue(vm.state.value.canSave)
        vm.save()
        assertTrue(vm.state.value.saved)
        val profile = (g.profiles.get() as DocumentState.Available).value
        assertEquals("Ravi", profile.name)
        assertEquals(178.0, profile.heightCm, 0.0)
        assertEquals(Goal.LOSE, profile.goal)
        assertEquals(TargetMode.AUTO, profile.calorieMode)
        val log = (g.weights.get() as DocumentState.Available).value
        assertEquals(80.0, log.entries.single().weightKg, 0.0)
    }

    @Test
    fun imperialInputIsStoredCanonically() = runTest {
        val g = TestGraph(tmp.root)
        val vm = vm(g)
        vm.fillValid()
        vm.onHeightUnit(HeightUnit.FT_IN)
        vm.onHeightFeet("5")
        vm.onHeightInches("10")
        vm.onWeightUnit(WeightUnit.LB)
        vm.onWeight("176.4")
        vm.save()
        val profile = (g.profiles.get() as DocumentState.Available).value
        assertEquals(177.8, profile.heightCm, 1e-9)
        assertEquals(176.4 * 0.45359237, profile.weightKg, 1e-9)
    }

    @Test
    fun switchingUnitsConvertsTypedValues() = runTest {
        val vm = vm(TestGraph(tmp.root))
        vm.onHeightCm("177.8")
        vm.onHeightUnit(HeightUnit.FT_IN)
        assertEquals("5", vm.state.value.heightFeet)
        assertEquals("10", vm.state.value.heightInches)
        vm.onWeight("80")
        vm.onWeightUnit(WeightUnit.LB)
        assertEquals("176.4", vm.state.value.weight)
    }

    @Test
    fun invalidValuesShowInlineErrorsAndDisableSaving() = runTest {
        val vm = vm(TestGraph(tmp.root))
        vm.fillValid()
        vm.onHeightCm("10")
        assertEquals(FieldError.OUT_OF_RANGE, vm.state.value.errors[ProfileField.HEIGHT])
        assertFalse(vm.state.value.canSave)
        vm.onHeightCm(".")
        assertEquals(FieldError.NOT_A_NUMBER, vm.state.value.errors[ProfileField.HEIGHT])
        vm.onHeightCm("178")
        vm.onBirthDate(LocalDate.of(2030, 1, 1))
        assertEquals(FieldError.IN_FUTURE, vm.state.value.errors[ProfileField.BIRTH_DATE])
        assertFalse(vm.state.value.canSave)
    }

    @Test
    fun inchesOfTwelveOrMoreAreNotAccepted() = runTest {
        val vm = vm(TestGraph(tmp.root))
        vm.onHeightUnit(HeightUnit.FT_IN)
        vm.onHeightFeet("5")
        vm.onHeightInches("12")
        assertEquals(FieldError.NOT_A_NUMBER, vm.state.value.errors[ProfileField.HEIGHT])
    }

    @Test
    fun sexOtherRequiresAManualTargetWithGuidance() = runTest {
        val g = TestGraph(tmp.root)
        val vm = vm(g)
        vm.fillValid()
        vm.onSex(Sex.OTHER)
        assertEquals(AutoUnavailableReason.NO_APPLICABLE_EQUATION, vm.state.value.autoUnavailable)
        assertFalse(vm.state.value.canSave)
        vm.onCalorieMode(TargetMode.MANUAL)
        assertTrue(ProfileField.MANUAL_TARGET in vm.state.value.missing)
        vm.onManualTarget("2100")
        assertTrue(vm.state.value.canSave)
        vm.save()
        val profile = (g.profiles.get() as DocumentState.Available).value
        assertEquals(TargetMode.MANUAL, profile.calorieMode)
        assertEquals(2100.0, profile.manualCalorieTarget ?: 0.0, 0.0)
    }

    @Test
    fun minorRequiresAManualTarget() = runTest {
        val g = TestGraph(tmp.root)
        val vm = vm(g)
        vm.fillValid()
        vm.onBirthDate(g.clock.today.minusYears(16))
        assertEquals(AutoUnavailableReason.AGE_OUTSIDE_RANGE, vm.state.value.autoUnavailable)
        assertFalse(vm.state.value.canSave)
    }

    @Test
    fun duplicateSubmissionsCreateOneProfile() = runTest {
        val gate = StandardTestDispatcher(testScheduler)
        val g = TestGraph(tmp.root, io = gate)
        val vm = vm(g)
        advanceUntilIdle()
        vm.fillValid()
        vm.save()
        assertTrue(vm.state.value.saving)
        vm.save() // ignored while saving
        vm.save()
        advanceUntilIdle()
        assertTrue(vm.state.value.saved)
        assertNull(vm.state.value.message) // no CONFLICT from a second create
        vm.onSavedHandled()
        vm.save() // ignored after completion
        advanceUntilIdle()
        assertNull(vm.state.value.message)
        assertEquals(1, (g.weights.get() as DocumentState.Available).value.entries.size)
    }

    @Test
    fun failedSaveKeepsInputAndDoesNotReportSuccess() = runTest {
        val faulty = FaultyFileOps()
        val g = TestGraph(tmp.root, ops = faulty)
        val vm = vm(g)
        vm.fillValid()
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED, matches = { it.name.startsWith("profile.json") })
        vm.save()
        val s = vm.state.value
        assertEquals(UserMessage.SAVE_FAILED, s.message)
        assertFalse(s.saved)
        assertFalse(s.saving)
        assertEquals("80", s.weight)
        assertEquals("178", s.heightCm)
        assertTrue(s.canSave)
        vm.save() // retry succeeds once storage works again
        assertTrue(vm.state.value.saved)
    }

    @Test
    fun editModePrefillsAndUpdatesWithoutTouchingWeightOrIdentity() = runTest {
        val g = TestGraph(tmp.root)
        val original = g.profile()
        g.createProfile(original)
        g.clock.advance(Duration.ofHours(1))
        val vm = vm(g, ProfileFormMode.EDIT)
        val s = vm.state.value
        assertEquals("Ravi", s.name)
        assertEquals("178", s.heightCm)
        assertFalse(s.showsWeight)
        assertTrue(s.canSave)
        vm.onName("Ravi K")
        vm.onActivity(ActivityLevel.ACTIVE)
        vm.save()
        val updated = (g.profiles.get() as DocumentState.Available).value
        assertEquals("Ravi K", updated.name)
        assertEquals(ActivityLevel.ACTIVE, updated.activityLevel)
        assertEquals(original.id, updated.id)
        assertEquals(original.createdAt, updated.createdAt)
        assertEquals(original.weightKg, updated.weightKg, 0.0)
        assertEquals(g.clock.instant(), updated.updatedAt)
    }

    @Test
    fun editModeReportsMissingProfile() = runTest {
        val s = vm(TestGraph(tmp.root), ProfileFormMode.EDIT).state.value
        assertEquals(UserMessage.NOT_FOUND, s.loadError)
        assertFalse(s.canSave)
    }

    @Test
    fun replaceModeOverwritesOnlyAfterExplicitChoiceAndKeepsQuarantine() = runTest {
        val g = TestGraph(tmp.root)
        g.file("profile.json").writeText("{ damaged")
        val vm = vm(g, ProfileFormMode.REPLACE_UNREADABLE)
        vm.fillValid()
        vm.save()
        assertTrue(vm.state.value.saved)
        assertEquals("Ravi", (g.restarted().profiles.get() as DocumentState.Available).value.name)
        assertEquals(1, g.paths.root.listFiles { f -> f.name.startsWith("profile.json.corrupt-") }.orEmpty().size)
    }
}
