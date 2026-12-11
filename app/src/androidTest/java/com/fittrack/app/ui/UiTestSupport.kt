package com.fittrack.app.ui

import android.content.Context
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.fittrack.app.di.AppContainer
import com.fittrack.app.domain.model.profile.ActivityLevel
import com.fittrack.app.domain.model.profile.Goal
import com.fittrack.app.domain.model.profile.Profile
import com.fittrack.app.domain.model.profile.Sex
import com.fittrack.app.domain.model.profile.TargetMode
import com.fittrack.app.domain.model.progress.WeightEntry
import com.fittrack.app.domain.usecase.IdGenerator
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.runBlocking

/** Fixed "now" for UI tests: 11 Dec 2026, 12:00 in India. */
val TEST_CLOCK: Clock = Clock.fixed(Instant.parse("2026-12-11T06:30:00Z"), ZoneId.of("Asia/Kolkata"))
val TEST_TODAY: LocalDate = LocalDate.now(TEST_CLOCK)

const val TIMEOUT_MS = 10_000L

/** Isolated storage for one test (never the real `filesDir/fittrack`). */
fun newTestDir(): File {
    val context = ApplicationProvider.getApplicationContext<Context>()
    return File(context.cacheDir, "uitest-${UUID.randomUUID()}").also { it.mkdirs() }
}

fun testContainer(dir: File): AppContainer {
    var n = 0
    return AppContainer(
        ApplicationProvider.getApplicationContext(),
        clock = TEST_CLOCK,
        ids = IdGenerator { "ui-${++n}-${UUID.randomUUID()}" },
        storageRoot = File(dir, "fittrack"),
    )
}

fun testProfile(
    mode: TargetMode = TargetMode.AUTO,
    manual: Double? = null,
    name: String? = "Ravi",
) = Profile(
    id = "ui-profile", name = name, birthDate = LocalDate.of(1996, 12, 11), sex = Sex.MALE, heightCm = 178.0, weightKg = 80.0,
    activityLevel = ActivityLevel.MODERATE, goal = Goal.MAINTAIN, calorieMode = mode, manualCalorieTarget = manual,
    createdAt = TEST_CLOCK.instant(), updatedAt = TEST_CLOCK.instant(),
)

/** Stores a profile and one older measurement directly (so "today" is free for new entries). */
fun seedProfile(container: AppContainer, profile: Profile = testProfile(), weightDaysAgo: Long = 10, kg: Double = 80.0) = runBlocking {
    container.profileRepository.create(profile)
    container.weightRepository.initializeIfMissing(
        WeightEntry("seed", TEST_TODAY.minusDays(weightDaysAgo), kg, TEST_CLOCK.instant(), TEST_CLOCK.instant()),
    )
}

fun ComposeTestRule.waitFor(matcher: SemanticsMatcher, timeout: Long = TIMEOUT_MS) {
    waitUntil(timeout) { onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
}

fun ComposeTestRule.waitForTag(tag: String, timeout: Long = TIMEOUT_MS) = waitFor(hasTestTag(tag), timeout)

fun ComposeTestRule.waitForText(text: String, substring: Boolean = false, timeout: Long = TIMEOUT_MS) =
    waitFor(hasText(text, substring = substring), timeout)

fun ComposeTestRule.waitGone(tag: String, timeout: Long = TIMEOUT_MS) {
    waitUntil(timeout) { onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isEmpty() }
}

/** Opens a screen from a nav row and waits until the previous screen has left composition. */
fun ComposeTestRule.navigate(rowTag: String, fromScreen: String, toScreen: String) {
    onNodeWithTag(rowTag).performScrollTo().performClick()
    waitForTag(toScreen)
    waitGone(fromScreen)
}

fun ComposeTestRule.typeInto(tag: String, text: String) {
    onNodeWithTag(tag).performScrollTo().performTextReplacement(text)
}

/** Enters a date in the Material date picker's keyboard-input mode (US format on the test device). */
fun ComposeTestRule.pickDateByTyping(fieldTag: String, mmddyyyy: String) {
    onNodeWithTag(fieldTag).performScrollTo().performClick()
    waitFor(hasSetTextAction() and hasAnyAncestor(isDialog()))
    onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput(mmddyyyy)
    onNodeWithText("OK").performClick()
}

/** Fills the setup form with a valid adult profile (Male, 178 cm, 80 kg, moderately active, maintain). */
fun ComposeTestRule.fillValidSetup(name: String = "Ravi") {
    typeInto("field_name", name)
    pickDateByTyping("field_birth_date", "12111996")
    onNodeWithText("Male").performScrollTo().performClick()
    typeInto("field_height_cm", "178")
    typeInto("field_weight", "80")
    onNodeWithText("Moderately active").performScrollTo().performClick()
    onNodeWithText("Maintain weight").performScrollTo().performClick()
}

/**
 * Matches a value whether it is plain text or part of a merged accessibility description
 * (MetricDisplay reads label, value and unit as one phrase).
 */
fun hasValue(text: String): SemanticsMatcher =
    hasText(text, substring = true) or androidx.compose.ui.test.hasContentDescription(text, substring = true)

/** Matches a node whose accessibility error (announced by TalkBack) contains [text]. */
fun hasErrorContaining(text: String): SemanticsMatcher =
    SemanticsMatcher("error contains '$text'") { node ->
        node.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Error)?.contains(text) == true
    }

/** Waits until no snackbar (or other node) shows [text]. */
fun ComposeTestRule.waitTextGone(text: String, timeout: Long = TIMEOUT_MS) {
    // Snackbar timeouts run on the virtual Compose clock; move it past the short duration (4 s).
    mainClock.advanceTimeBy(6_000)
    waitUntil(timeout) { onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }
}
