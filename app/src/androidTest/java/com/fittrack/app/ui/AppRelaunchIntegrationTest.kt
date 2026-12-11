package com.fittrack.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fittrack.app.FitTrackApp
import com.fittrack.app.MainActivity
import java.io.File
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Launches the real activity with an isolated storage root. "Relaunch" closes the activity and
 * starts it again with a brand-new container (new caches and locks) over the same files, which is
 * what a process restart sees. A true process kill is covered by the manual checklist.
 */
@RunWith(AndroidJUnit4::class)
class AppRelaunchIntegrationTest {

    @get:Rule
    val rule = createEmptyComposeRule()

    private val app: FitTrackApp get() = ApplicationProvider.getApplicationContext()
    private lateinit var dir: File

    @Before
    fun setUp() {
        dir = newTestDir()
    }

    @After
    fun tearDown() {
        app.replaceContainerForTesting(null)
        dir.deleteRecursively()
    }

    private fun launchFresh(): ActivityScenario<MainActivity> {
        app.replaceContainerForTesting(testContainer(dir))
        return ActivityScenario.launch(MainActivity::class.java)
    }

    @Test
    fun createdProfileIsRestoredAfterRelaunch() {
        launchFresh().use {
            rule.waitForTag("screen_profile_form")
            rule.fillValidSetup(name = "Asha")
            rule.onNodeWithTag("button_save_profile").performScrollTo().performClick()
            rule.waitForTag("screen_home")
        }
        launchFresh().use {
            rule.waitForTag("screen_home")
            rule.waitForText("Hi, Asha")
        }
    }

    @Test
    fun themeChoicePersistsAfterRelaunch() {
        seedProfile(testContainer(dir))
        launchFresh().use {
            rule.waitForTag("screen_home")
            rule.navigate("nav_settings", "screen_home", "screen_settings")
            rule.onNodeWithText("Light").performScrollTo().performClick()
            rule.waitUntil(TIMEOUT_MS) { File(dir, "fittrack/settings.json").let { it.exists() && it.readText().contains("LIGHT") } }
        }
        launchFresh().use {
            rule.waitForTag("screen_home")
            rule.navigate("nav_settings", "screen_home", "screen_settings")
            rule.onNodeWithText("Light").assertIsSelected()
        }
    }

    @Test
    fun appWorksWithoutNetworkPermission() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertFalse(info.requestedPermissions.orEmpty().contains(Manifest.permission.INTERNET))
        // Every flow in this suite runs with no network access available to the app.
        seedProfile(testContainer(dir))
        launchFresh().use {
            rule.waitForTag("screen_home")
            assertTrue(File(dir, "fittrack/profile.json").exists())
        }
    }
}
