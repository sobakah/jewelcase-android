package io.github.sobakah.jewelcase.mobile

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun startsOnPlaylistsAndSwitchesDestinations() {
        compose.onNodeWithTag("screen_Playlists").assertIsDisplayed()
        compose.onNodeWithText("Playlists").assertIsSelected()

        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithTag("screen_Library").assertIsDisplayed()
        compose.onNodeWithText("Library").assertIsSelected()

        compose.onNodeWithText("Search").performClick()
        compose.onNodeWithTag("screen_Search").assertIsDisplayed()
    }
}
