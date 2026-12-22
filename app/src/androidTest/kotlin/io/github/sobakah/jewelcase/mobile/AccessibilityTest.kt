package io.github.sobakah.jewelcase.mobile

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResult.AccessibilityCheckResultType
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityValidator
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Google's Accessibility Test Framework over the screens a test reaches without a music folder
 * or a Spotify login (TalkBack pass, 2026-11-23): names, touch targets, contrast. Every
 * action below runs the checks again; a problem fails the test, low contrast too (a warning, which
 * the checks only log by themselves). A field with a letter or two confuses the contrast check.
 */
@RunWith(AndroidJUnit4::class)
class AccessibilityTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Before
    fun checks() = compose.enableAccessibilityChecks(
        AccessibilityValidator().setRunChecksFromRootView(
            true
        ).setThrowExceptionFor(AccessibilityCheckResultType.WARNING)
    )

    private fun tab(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    @Test
    fun theScreensWithoutDataPassTheChecks() {
        compose.onRoot().tryPerformAccessibilityChecks()
        tab("Playlists").performClick()
        compose.onRoot().tryPerformAccessibilityChecks()
        tab("Search").performClick()
        compose.onNodeWithText("Search Your Library and Spotify").performTextInput("Wildflower and more songs")
        compose.onRoot().tryPerformAccessibilityChecks()
        tab("Playlists").performClick()
        // The tab's bar: its search open, then its menu, and Settings from there.
        compose.onNodeWithContentDescription("Search Playlists").performClick()
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNodeWithContentDescription("Close Search").performClick()
        compose.onNodeWithContentDescription("More Options").performClick()
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNodeWithText("Settings").performClick()
        compose.onRoot().tryPerformAccessibilityChecks()
        compose.onNodeWithText("Shuffle Whole Albums").performScrollTo().performClick()
        compose.onNodeWithText("Look Things Up Online").performScrollTo()
        compose.onRoot().tryPerformAccessibilityChecks()
    }
}
