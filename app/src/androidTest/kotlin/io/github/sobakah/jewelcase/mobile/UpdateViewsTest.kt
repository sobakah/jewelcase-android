package io.github.sobakah.jewelcase.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.sobakah.jewelcase.mobile.ui.components.UpdateBanner
import io.github.sobakah.jewelcase.mobile.ui.components.UpdateDialog
import io.github.sobakah.jewelcase.mobile.ui.settings.UpdateRow
import io.github.sobakah.jewelcase.mobile.ui.theme.JewelcaseTheme
import io.github.sobakah.jewelcase.mobile.updates.Release
import io.github.sobakah.jewelcase.mobile.updates.Updates.State
import io.github.sobakah.jewelcase.mobile.updates.Version
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app's own updates on the screen: the banner, the dialog in each state, Settings' row. */
@RunWith(AndroidJUnit4::class)
class UpdateViewsTest {
    @get:Rule
    val compose = createComposeRule()

    private val release = Release(Version(1, 4, 0), "• Something new", Release.Apk("x", 13_000_000, null))
    private val done = mutableListOf<String>()

    @Test
    fun theBannerOpensAndPutsOff() {
        compose.enableAccessibilityChecks()
        compose.setContent {
            JewelcaseTheme { UpdateBanner(release, onOpen = { done += "open" }, onLater = { done += "later" }) }
        }
        compose.onNodeWithText("Jewelcase 1.4.0 is available").performClick()
        compose.onNodeWithContentDescription("Later").performClick()
        assertEquals(listOf("open", "later"), done)
    }

    @Test
    fun theDialogGoesFromTheNotesToTheDownloadAndCloses() {
        compose.enableAccessibilityChecks()
        var state by mutableStateOf<State>(State.Available(release, problem = "No room"))
        compose.setContent {
            JewelcaseTheme {
                UpdateDialog(
                    state,
                    onInstall = { done += "install" },
                    onLater = { done += "later" },
                    onSkip = { done += "skip" },
                    onCancel = { done += "cancel" },
                    onDismiss = { done += "dismiss" }
                )
            }
        }
        compose.onNodeWithText("• Something new").assertIsDisplayed()
        compose.onNodeWithText("No room").assertIsDisplayed()
        compose.onNodeWithText("Install").performClick()
        state = State.Downloading(release, 6_500_000)
        compose.onNodeWithText("Downloading the update", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        state = State.UpToDate
        compose.waitForIdle()
        assertEquals(listOf("install", "cancel", "dismiss"), done)
    }

    @Test
    fun settingsRowChecksOrOpens() {
        var state by mutableStateOf<State>(State.Idle)
        compose.setContent {
            JewelcaseTheme {
                Column { UpdateRow(state, onCheck = { done += "check" }, onOpen = { done += "open" }) }
            }
        }
        compose.onNodeWithText("Check Now").performClick()
        state = State.Failed("No connection")
        compose.onNodeWithText("The check failed: No connection").performClick()
        state = State.Available(release)
        compose.onNodeWithText("Update to 1.4.0").performClick()
        compose.onRoot().tryPerformAccessibilityChecks()
        assertEquals(listOf("check", "check", "open"), done)
    }
}
