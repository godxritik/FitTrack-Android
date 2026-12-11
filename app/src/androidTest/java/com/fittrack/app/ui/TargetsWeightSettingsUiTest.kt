package com.fittrack.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fittrack.app.di.AppContainer
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.settings.ThemePreference
import com.fittrack.app.domain.model.workout.WeightUnit
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.ui.app.FitTrackAppRoot
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TargetsWeightSettingsUiTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var dir: File
    private lateinit var container: AppContainer

    @Before
    fun setUp() {
        dir = newTestDir()
        container = testContainer(dir)
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun launchAtHome(profile: com.fittrack.app.domain.model.profile.Profile = testProfile()) {
        seedProfile(container, profile)
        rule.setContent { FitTrackAppRoot(container) }
        rule.waitForTag("screen_home")
    }

    private fun profile() = (runBlocking { container.profileRepository.get() } as DocumentState.Available).value

    @Test
    fun switchingToManualTargetShowsPreviewAndSaves() {
        launchAtHome()
        rule.navigate("nav_targets", "screen_home", "screen_targets")
        rule.onNode(hasText("Manual") and hasAnyAncestor(hasTestTag("target_mode"))).performClick()
        rule.typeInto("field_manual_target", "2100")
        rule.waitFor(hasValue("2,100"))
        rule.onNodeWithTag("button_save_targets").performScrollTo().performClick()
        rule.waitForText("Saved")
        rule.waitTextGone("Saved") // the snackbar covers the bottom button while visible
        assertEquals(TargetMode.MANUAL, profile().calorieMode)
        assertEquals(2100.0, profile().manualCalorieTarget ?: 0.0, 0.0)
        // And back to automatic: the stored manual value is kept for later.
        rule.onNode(hasText("Automatic") and hasAnyAncestor(hasTestTag("target_mode"))).performScrollTo().performClick()
        rule.onNodeWithTag("button_save_targets").performScrollTo().performClick()
        rule.waitUntil(TIMEOUT_MS) { profile().calorieMode == TargetMode.AUTO }
        assertEquals(2100.0, profile().manualCalorieTarget ?: 0.0, 0.0)
    }

    @Test
    fun automaticBreakdownIsExpandable() {
        launchAtHome()
        rule.navigate("nav_targets", "screen_home", "screen_targets")
        rule.onNodeWithTag("toggle_explanation").performScrollTo().performClick()
        rule.waitForTag("explanation")
        rule.onNodeWithText("Mifflin–St Jeor equation", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun incompatibleMacroOverrideIsReportedAndSaveDisabled() {
        launchAtHome()
        rule.navigate("nav_targets", "screen_home", "screen_targets")
        rule.typeInto("field_protein", "700")
        rule.waitForText("more calories than your daily target", substring = true)
        rule.onNodeWithTag("button_save_targets").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("button_reset_macros").performScrollTo().performClick()
        rule.waitUntil(TIMEOUT_MS) { rule.onAllNodes(hasText("more calories than your daily target", substring = true)).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun addingAWeightShowsInHistoryAndRecalculatesTheTarget() {
        launchAtHome()
        rule.waitFor(hasValue("2,740"))
        rule.navigate("nav_weight", "screen_home", "screen_weight")
        rule.onNodeWithTag("button_add_weight").performScrollTo().performClick()
        rule.waitForTag("field_weight_value")
        rule.onNodeWithTag("field_weight_value").performTextReplacement("70")
        rule.onNodeWithTag("button_save_weight").performClick()
        rule.waitForTag("weight_row_$TEST_TODAY")
        rule.onNodeWithTag("metric_change").assertIsDisplayed()
        rule.waitFor(hasValue("−10"))
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Back")).performClick()
        rule.waitForTag("screen_home")
        // 70 kg: (1767.5 − 100) × 1.55 = 2584.6
        rule.waitFor(hasValue("2,585"))
    }

    @Test
    fun secondMeasurementOnTheSameDateIsRejected() {
        launchAtHome()
        rule.navigate("nav_weight", "screen_home", "screen_weight")
        repeat(2) { attempt ->
            rule.onNodeWithTag("button_add_weight").performScrollTo().performClick()
            rule.waitForTag("field_weight_value")
            rule.onNodeWithTag("field_weight_value").performTextReplacement("79")
            rule.onNodeWithTag("button_save_weight").performClick()
            if (attempt == 0) rule.waitGone("field_weight_value") // first save closes the dialog
        }
        rule.waitFor(hasErrorContaining("already a measurement on this date"))
        val log = runBlocking { container.weightRepository.get() } as DocumentState.Available
        assertEquals(2, log.value.entries.size)
    }

    @Test
    fun manualTargetStaysWhenWeightChanges() {
        launchAtHome(testProfile(mode = TargetMode.MANUAL, manual = 2300.0))
        rule.waitFor(hasValue("2,300"))
        rule.navigate("nav_weight", "screen_home", "screen_weight")
        rule.onNodeWithTag("button_add_weight").performScrollTo().performClick()
        rule.waitForTag("field_weight_value")
        rule.onNodeWithTag("field_weight_value").performTextReplacement("65")
        rule.onNodeWithTag("button_save_weight").performClick()
        rule.waitForTag("weight_row_$TEST_TODAY")
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Back")).performClick()
        rule.waitForTag("screen_home")
        rule.waitFor(hasValue("2,300"))
    }

    @Test
    fun settingsChangeThemeAndUnitsWithoutRewritingMeasurements() {
        launchAtHome()
        val weightFileBefore = File(dir, "fittrack/weight_log.json").readText()
        rule.navigate("nav_settings", "screen_home", "screen_settings")
        rule.onNodeWithText("Dark").performScrollTo().performClick()
        rule.onNodeWithText("lb").performScrollTo().performClick()
        rule.waitUntil(TIMEOUT_MS) {
            val s = runBlocking { container.settingsRepository.observe().first { it !is DocumentState.Loading } }
            (s as? DocumentState.Available)?.value?.let { it.theme == ThemePreference.DARK && it.weightUnit == WeightUnit.LB } == true
        }
        rule.onNodeWithText("Dark").assertIsSelected()
        assertEquals(weightFileBefore, File(dir, "fittrack/weight_log.json").readText())
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Back")).performClick()
        rule.waitForTag("screen_home")
        rule.navigate("nav_weight", "screen_home", "screen_weight")
        rule.waitFor(hasText("176.4 lb", substring = true)) // 80 kg shown in pounds
    }

    @Test
    fun exerciseAddBackIsDisabledForAutomaticTargets() {
        launchAtHome()
        rule.navigate("nav_targets", "screen_home", "screen_targets")
        rule.onNodeWithTag("switch_add_back").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("already include your regular exercise", substring = true).performScrollTo().assertIsDisplayed()
        assertTrue(!profile().remainingIncludesExercise)
    }
}
