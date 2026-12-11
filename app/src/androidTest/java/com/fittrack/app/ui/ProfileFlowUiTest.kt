package com.fittrack.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fittrack.app.di.AppContainer
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.repository.DocumentState
import com.fittrack.app.ui.app.FitTrackAppRoot
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileFlowUiTest {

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

    private fun launch() = rule.setContent { FitTrackAppRoot(container) }

    @Test
    fun missingProfileOpensTheTemporarySetup() {
        launch()
        rule.waitForTag("screen_profile_form")
        rule.onNodeWithText("Set up your profile").assertIsDisplayed()
        rule.onNodeWithTag("button_save_profile").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun existingProfileStartsAtHomeWithItsTarget() {
        seedProfile(container)
        launch()
        rule.waitForTag("screen_home")
        rule.waitForTag("metric_daily_target")
        // 80 kg, 178 cm, 30 y, male, moderately active, maintain: 1767.5 × 1.55 = 2739.6
        rule.onNodeWithText("Hi, Ravi").assertIsDisplayed()
        rule.waitFor(hasValue("2,740"))
        rule.onNodeWithText("Your daily dashboard", substring = true).assertIsDisplayed()
    }

    @Test
    fun creatingAProfileGoesHomeAndPersistsIt() {
        launch()
        rule.waitForTag("screen_profile_form")
        rule.fillValidSetup()
        rule.onNodeWithTag("button_save_profile").performScrollTo().assertIsEnabled().performClick()
        rule.waitForTag("screen_home")
        rule.waitForText("Hi, Ravi")
        val stored = runBlocking { container.profileRepository.get() }
        assertTrue(stored is DocumentState.Available)
        val log = runBlocking { container.weightRepository.get() } as DocumentState.Available
        assertEquals(80.0, log.value.entries.single().weightKg, 0.0)
    }

    @Test
    fun invalidInputShowsInlineMessageAndBlocksSaving() {
        launch()
        rule.waitForTag("screen_profile_form")
        rule.fillValidSetup()
        rule.typeInto("field_height_cm", "10")
        rule.waitForText("This height is outside the supported range", substring = true)
        rule.onNodeWithTag("button_save_profile").performScrollTo().assertIsNotEnabled()
        rule.typeInto("field_height_cm", "178")
        rule.onNodeWithTag("button_save_profile").performScrollTo().assertIsEnabled()
    }

    @Test
    fun activityAndGoalSelectionsAreRequiredAndSelectable() {
        launch()
        rule.waitForTag("screen_profile_form")
        rule.onNodeWithText("Still needed", substring = true).performScrollTo().assertIsDisplayed()
        rule.fillValidSetup()
        rule.onNodeWithText("Very active").performScrollTo().performClick()
        rule.onNodeWithText("Fat loss").performScrollTo().performClick()
        rule.onNodeWithTag("button_save_profile").performScrollTo().performClick()
        rule.waitForTag("screen_home")
        val profile = (runBlocking { container.profileRepository.get() } as DocumentState.Available).value
        assertEquals(com.fittrack.app.domain.model.profile.ActivityLevel.ACTIVE, profile.activityLevel)
        assertEquals(com.fittrack.app.domain.model.profile.Goal.LOSE, profile.goal)
    }

    @Test
    fun sexOtherIsGuidedToAManualTarget() {
        launch()
        rule.waitForTag("screen_profile_form")
        rule.fillValidSetup()
        rule.onNodeWithText("Other").performScrollTo().performClick()
        rule.waitForText("Mifflin–St Jeor equations", substring = true)
        rule.onNodeWithTag("button_save_profile").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Use a manual target").performScrollTo().performClick()
        rule.typeInto("field_manual_target", "2100")
        rule.onNodeWithTag("button_save_profile").performScrollTo().assertIsEnabled().performClick()
        rule.waitForTag("screen_home")
        val profile = (runBlocking { container.profileRepository.get() } as DocumentState.Available).value
        assertEquals(TargetMode.MANUAL, profile.calorieMode)
        rule.waitFor(hasValue("2,100"))
    }

    @Test
    fun editingTheProfileUpdatesTheOverview() {
        seedProfile(container)
        launch()
        rule.waitForTag("screen_home")
        rule.navigate("nav_profile", "screen_home", "profile_overview")
        rule.navigate("nav_edit_profile", "profile_overview", "screen_profile_form")
        rule.waitForTag("field_name")
        rule.typeInto("field_name", "Ravi Kumar")
        rule.onNodeWithTag("button_save_profile").performScrollTo().performClick()
        rule.waitForTag("profile_overview")
        rule.waitForText("Ravi Kumar")
        assertEquals("Ravi Kumar", (runBlocking { container.profileRepository.get() } as DocumentState.Available).value.name)
    }

    @Test
    fun backNavigationReturnsHomeAndDoubleTapsDoNotDuplicateScreens() {
        seedProfile(container)
        launch()
        rule.waitForTag("screen_home")
        // Two quick taps: only one Settings screen may be pushed.
        rule.onNodeWithTag("nav_settings").performScrollTo().performTouchInput {
            click()
            advanceEventTime(40)
            click()
        }
        rule.waitForTag("screen_settings")
        rule.onNodeWithContentDescriptionBack()
        rule.waitForTag("screen_home")
        rule.waitGone("screen_settings")
    }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onNodeWithContentDescriptionBack() {
    onNode(androidx.compose.ui.test.hasContentDescription("Back")).performClick()
}
