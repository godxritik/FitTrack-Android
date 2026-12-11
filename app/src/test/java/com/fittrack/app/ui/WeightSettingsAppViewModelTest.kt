@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.fittrack.app.ui

import com.fittrack.app.data.storage.FaultyFileOps
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.settings.ThemePreference
import com.fittrack.app.domain.model.workout.CalorieMode
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.repository.DataErrorKind
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.domain.units.HeightUnit
import com.fittrack.app.testing.MainDispatcherRule
import com.fittrack.app.testing.TestGraph
import com.fittrack.app.ui.app.AppViewModel
import com.fittrack.app.ui.app.StartDestination
import com.fittrack.app.ui.common.FieldError
import com.fittrack.app.ui.common.UserMessage
import com.fittrack.app.ui.settings.SettingsViewModel
import com.fittrack.app.ui.weight.WeightHistoryViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class WeightSettingsAppViewModelTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @get:Rule
    val main = MainDispatcherRule()

    private suspend fun graph(ops: com.fittrack.app.data.storage.FileOps = com.fittrack.app.data.storage.JvmFileOps()): TestGraph {
        val g = TestGraph(tmp.root, ops = ops)
        g.createProfile(g.profile(weightKg = 80.0))
        return g
    }

    private fun weightVm(g: TestGraph) = WeightHistoryViewModel(g.weights, g.profiles, g.settings, g.profileTargets, g.clock, g.ids)

    // ---------------- weight history ----------------

    @Test
    fun historyStartsWithTheInitialMeasurement() = runTest {
        val s = weightVm(graph()).state.value
        assertEquals(1, s.rows.size)
        assertEquals(80.0, s.currentKg ?: 0.0, 0.0)
        assertEquals(80.0, s.startingKg ?: 0.0, 0.0)
        assertEquals(0.0, s.changeKg ?: 1.0, 0.0)
    }

    @Test
    fun addHistoricalMeasurementInPoundsStoresKilogramsAndKeepsNewestCurrent() = runTest {
        val g = graph()
        g.settings.update { it.copy(weightUnit = WeightUnit.LB) }
        val vm = weightVm(g)
        vm.startAdd()
        vm.onEditorDate(g.clock.today.minusDays(30))
        vm.onEditorText("200")
        vm.saveEditor()
        val s = vm.state.value
        assertNull(s.editor)
        assertEquals(UserMessage.SAVED, s.message)
        assertEquals(2, s.rows.size)
        assertEquals(g.clock.today, s.rows.first().date) // newest first
        assertEquals(80.0, s.currentKg ?: 0.0, 0.0) // the older entry did not become current
        assertEquals(200 * 0.45359237, s.startingKg ?: 0.0, 1e-9)
        assertEquals(200 * 0.45359237, s.rows.last().weightKg, 1e-9)
    }

    @Test
    fun sameDateIsReportedAndNothingIsOverwritten() = runTest {
        val g = graph()
        val vm = weightVm(g)
        vm.startAdd()
        vm.onEditorText("70")
        vm.saveEditor()
        assertEquals(FieldError.DATE_TAKEN, vm.state.value.editor?.dateError)
        assertEquals(80.0, vm.state.value.rows.single().weightKg, 0.0)
    }

    @Test
    fun invalidAndMissingValuesAreReportedInline() = runTest {
        val vm = weightVm(graph())
        vm.startAdd()
        vm.saveEditor()
        assertEquals(FieldError.REQUIRED, vm.state.value.editor?.weightError)
        vm.onEditorText(".")
        vm.saveEditor()
        assertEquals(FieldError.NOT_A_NUMBER, vm.state.value.editor?.weightError)
        vm.onEditorDate(vm.state.value.today?.minusDays(1) ?: error("today"))
        vm.onEditorText("5")
        vm.saveEditor()
        assertEquals(FieldError.OUT_OF_RANGE, vm.state.value.editor?.weightError)
    }

    @Test
    fun futureDateIsRejected() = runTest {
        val g = graph()
        val vm = weightVm(g)
        vm.startAdd()
        vm.onEditorDate(g.clock.today.plusDays(1))
        vm.onEditorText("79")
        vm.saveEditor()
        assertEquals(FieldError.IN_FUTURE, vm.state.value.editor?.dateError)
    }

    @Test
    fun editAndDeleteWithConfirmation() = runTest {
        val g = graph()
        val vm = weightVm(g)
        vm.startAdd()
        vm.onEditorDate(g.clock.today.minusDays(7))
        vm.onEditorText("82")
        vm.saveEditor()
        val older = vm.state.value.rows.last()
        vm.startEdit(older.id)
        vm.onEditorText("83")
        vm.saveEditor()
        assertEquals(83.0, vm.state.value.rows.last().weightKg, 0.0)
        assertEquals(83.0, vm.state.value.startingKg ?: 0.0, 0.0)

        vm.requestDelete(older.id)
        assertEquals(older.id, vm.state.value.pendingDelete?.id)
        vm.cancelDelete()
        assertEquals(2, vm.state.value.rows.size) // nothing deleted without confirmation
        vm.requestDelete(older.id)
        vm.confirmDelete()
        assertEquals(1, vm.state.value.rows.size)
        assertEquals(UserMessage.DELETED, vm.state.value.message)
    }

    @Test
    fun deletingTheLatestMeasurementMakesThePreviousOneCurrent() = runTest {
        val g = graph()
        val vm = weightVm(g)
        vm.startAdd()
        vm.onEditorDate(g.clock.today.minusDays(3))
        vm.onEditorText("85")
        vm.saveEditor()
        val newest = vm.state.value.rows.first()
        vm.requestDelete(newest.id)
        vm.confirmDelete()
        assertEquals(85.0, vm.state.value.currentKg ?: 0.0, 0.0)
    }

    @Test
    fun lastMeasurementCannotBeDeleted() = runTest {
        val vm = weightVm(graph())
        vm.requestDelete(vm.state.value.rows.single().id)
        assertNull(vm.state.value.pendingDelete)
        assertEquals(UserMessage.LAST_ENTRY, vm.state.value.message)
    }

    @Test
    fun failedSaveKeepsTheDialogOpenWithInput() = runTest {
        val faulty = FaultyFileOps()
        val g = graph(faulty)
        val vm = weightVm(g)
        vm.startAdd()
        vm.onEditorDate(g.clock.today.minusDays(2))
        vm.onEditorText("79")
        faulty.failOn(FaultyFileOps.Op.WRITE_SYNCED, matches = { it.name.startsWith("weight_log.json") })
        vm.saveEditor()
        assertEquals(UserMessage.SAVE_FAILED, vm.state.value.message)
        assertEquals("79", vm.state.value.editor?.text)
        assertFalse(vm.state.value.editor?.saving ?: true)
    }

    // ---------------- settings ----------------

    @Test
    fun themeAndUnitsPersistAndCanonicalValuesStayUnchanged() = runTest {
        val g = graph()
        val before = g.file("profile.json").readText()
        val vm = SettingsViewModel(g.settings, g.profiles)
        vm.setTheme(ThemePreference.DARK)
        vm.setWeightUnit(WeightUnit.LB)
        vm.setHeightUnit(HeightUnit.FT_IN)
        val restored = (g.restarted().settings.observe().first { it !is DocumentState.Loading } as DocumentState.Available).value
        assertEquals(ThemePreference.DARK, restored.theme)
        assertEquals(WeightUnit.LB, restored.weightUnit)
        assertEquals(HeightUnit.FT_IN, restored.heightUnit)
        assertEquals(before, g.file("profile.json").readText()) // display units never rewrite measurements
        assertTrue(g.file("weight_log.json").readText().contains("\"weightKg\":80.0"))
    }

    @Test
    fun calculationPreferencesAreStoredInTheProfileAndAddBackNeedsEligibility() = runTest {
        val g = graph()
        val vm = SettingsViewModel(g.settings, g.profiles)
        assertEquals(CalorieMode.NET, vm.state.value.workoutMode)
        vm.setWorkoutMode(CalorieMode.GROSS)
        assertEquals(CalorieMode.GROSS, (g.profiles.get() as DocumentState.Available).value.workoutCalorieMode)
        vm.setAddBack(true) // automatic target: refused
        assertFalse((g.profiles.get() as DocumentState.Available).value.remainingIncludesExercise)
        g.profiles.update { it.copy(calorieMode = TargetMode.MANUAL, manualCalorieTarget = 2000.0, manualTargetExcludesExercise = true) }
        assertTrue(vm.state.value.addBackEligible)
        vm.setAddBack(true)
        assertTrue((g.profiles.get() as DocumentState.Available).value.exerciseAddBackEffective)
    }

    @Test
    fun unreadableSettingsAreReportedAndResetOnlyExplicitly() = runTest {
        val g = graph()
        g.file("settings.json").writeText("broken")
        val vm = SettingsViewModel(g.settings, g.profiles)
        assertEquals(DataErrorKind.CORRUPTED, vm.state.value.settingsError)
        vm.setTheme(ThemePreference.DARK) // refused while unreadable
        assertEquals("broken", g.file("settings.json").readText())
        assertTrue(vm.state.value.canResetSettings)
        vm.resetSettings()
        assertNull(vm.state.value.settingsError)
        vm.setTheme(ThemePreference.LIGHT)
        assertEquals(ThemePreference.LIGHT, vm.state.value.settings.theme)
    }

    @Test
    fun newerSettingsCannotBeReset() = runTest {
        val g = graph()
        g.file("settings.json").writeText("""{"schemaVersion":9}""")
        val vm = SettingsViewModel(g.settings, g.profiles)
        assertEquals(DataErrorKind.UNSUPPORTED_VERSION, vm.state.value.settingsError)
        assertFalse(vm.state.value.canResetSettings)
    }

    // ---------------- app start ----------------

    private fun appVm(g: TestGraph) = AppViewModel(g.profiles, g.settings, g.repairInitialWeight) {}

    @Test
    fun startGoesToSetupWithoutProfileAndHomeWithProfile() = runTest {
        assertEquals(StartDestination.Setup, appVm(TestGraph(tmp.newFolder())).state.value.start)
        assertEquals(StartDestination.Home, appVm(graph()).state.value.start)
    }

    @Test
    fun startDestinationIsLatchedWhenProfileIsCreatedLater() = runTest {
        val g = TestGraph(tmp.root)
        val vm = appVm(g)
        g.createProfile(g.profile())
        assertEquals(StartDestination.Setup, vm.state.value.start)
        assertTrue(vm.state.value.profileStatus is DocumentState.Available)
    }

    @Test
    fun unreadableProfileGoesToProblemScreen() = runTest {
        val g = TestGraph(tmp.root)
        g.file("profile.json").writeText("{ damaged")
        assertEquals(StartDestination.Problem(DataErrorKind.CORRUPTED), appVm(g).state.value.start)
        val h = TestGraph(tmp.newFolder())
        h.file("profile.json").writeText("""{"schemaVersion":5}""")
        assertEquals(StartDestination.Problem(DataErrorKind.UNSUPPORTED_VERSION), appVm(h).state.value.start)
    }

    @Test
    fun themeFollowsSettingsAndFallsBackToSystemWhenUnreadable() = runTest {
        val g = graph()
        val vm = appVm(g)
        assertEquals(ThemePreference.SYSTEM, vm.state.value.theme)
        g.settings.update { it.copy(theme = ThemePreference.LIGHT) }
        assertEquals(ThemePreference.LIGHT, vm.state.value.theme)
        val h = TestGraph(tmp.newFolder())
        h.file("settings.json").writeText("broken")
        assertEquals(ThemePreference.SYSTEM, appVm(h).state.value.theme)
    }

    @Test
    fun startupRepairsMissingInitialWeight() = runTest {
        val g = TestGraph(tmp.root)
        g.profiles.create(g.profile(weightKg = 77.0)) // profile without history, as after an interrupted creation
        appVm(g)
        val log = (g.weights.get() as DocumentState.Available).value
        assertEquals(77.0, log.entries.single().weightKg, 0.0)
    }
}
