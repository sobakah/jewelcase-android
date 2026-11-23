package io.github.sobakah.jewelcase.mobile

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /** The navigation bar's item, not a screen title of the same name. */
    private fun tab(label: String) =
        compose.onNode(hasText(label) and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

    @Test
    fun startsOnTheLibraryAndSwitchesDestinations() {
        compose.onNodeWithTag("screen_Library").assertIsDisplayed()
        tab("Library").assertIsSelected()

        tab("Playlists").performClick()
        compose.onNodeWithTag("screen_Playlists").assertIsDisplayed()
        tab("Playlists").assertIsSelected()

        tab("Search").performClick()
        compose.onNodeWithTag("screen_Search").assertIsDisplayed()
    }

    @Test
    fun backOnAnotherTabGoesToTheLibrary() {
        tab("Search").performClick()
        compose.onNodeWithTag("screen_Search").assertIsDisplayed()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("screen_Library").assertIsDisplayed()
        tab("Library").assertIsSelected()
    }
}
