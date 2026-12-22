package io.github.sobakah.jewelcase.mobile

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
        back()
        compose.onNodeWithTag("screen_Library").assertIsDisplayed()
        tab("Library").assertIsSelected()
    }

    /** From the Playlists' menu (the Library has none without a music folder). */
    private fun openFromTheMenu(item: String) {
        tab("Playlists").performClick()
        compose.onNodeWithContentDescription("More Options").performClick()
        compose.onNodeWithText(item).performClick()
    }

    @Test
    fun aTabKeepsItsPagesAndItsSearch() {
        openFromTheMenu("Listening Statistics")
        compose.onNodeWithContentDescription("Back").assertIsDisplayed()
        tab("Search").performClick()
        compose.onNodeWithText("Search Your Library and Spotify").performTextInput("moon")

        tab("Playlists").performClick()
        compose.onNodeWithText("Listening Statistics").assertIsDisplayed()
        tab("Search").performClick()
        compose.onNodeWithText("moon").assertIsDisplayed()
    }

    private fun back() = compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
}
